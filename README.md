# thesis-back-quarkus (Core + Documentos)

Gradle multiproject with `:core` (API, PostgreSQL/Flyway, business rules),
`:documentos` (independent service, no database: renders documents and stores them in a
private S3 bucket) and `:documentos-contract` (typed projections, not a third service).
Every download goes through `POST …/exportaciones` plus a one-use ticket from Core.

Quarkus backend for the SERCOP propuestas técnico-económicas platform —
a cloud-native web application that automates APU calculation, budget
consolidation, and execution-schedule generation for Ecuadorian public
procurement bids (LOSNCP / SERCOP).

**Thesis:** *Diseño e implementación de una plataforma cloud-native para
la automatización y optimización de la elaboración de propuestas
técnico-económicas en proyectos de obras civiles*
Universidad Central del Ecuador — FICA — Computación.
Authors: Emil Verkade, Kevin Andrade. 24-week / 6-month timeline.

---

## Where the design lives

This repo contains code. **All design decisions live in `../thesis-docs/`**:

| Document | What it decides |
|---|---|
| `../thesis-docs/PROJECT_SPEC.md` | Scope, objectives, out-of-scope, methodology |
| `../thesis-docs/plan/backend/01-quarkus-backend.md` | Stack (Quarkus, Panache, POI, OpenPDF, JWT/bcrypt) |
| `../thesis-docs/plan/architecture/06-database-schema.md` | Full DDL — canonical |
| `../thesis-docs/plan/architecture/07-api-contract.md` | REST contract per endpoint |
| `../thesis-docs/plan/architecture/08-codebase-design.md` | Module map, deep-module discipline |
| `../thesis-docs/plan/domain/02-data-model.md` | Motor de cálculo formulas (§16) — non-negotiable |
| `../thesis-docs/plan/roadmap/01-plan-iteraciones-xp.md` | 12 iteration plan (I-01…I-12), TC/GM/CHK ids |
| `../thesis-docs/plan/quality/02-catalogo-pruebas.md` | Test-case catalog and golden masters |

Code changes that alter documented behavior must be reflected upstream in
the same commit set. Do not divergently re-decide things here.

---

## Stack

- Java 25 (toolchain) · Gradle 9.8.2 (wrapper) · Quarkus 3.40.1.1
- Core: Panache ORM (Hibernate) · PostgreSQL 18; Documentos: sin PostgreSQL
- Flyway migrations
- SmallRye JWT (bcrypt via Elytron)
- SmallRye OpenAPI · Swagger UI at `/q/swagger-ui`
- Documentos: Apache POI (xlsx, docx) + OpenPDF (pdf); MSPDI XML for the cronograma
- JUnit 5 · RestAssured · jqwik (property tests)
- Dev Services (auto-Postgres) in tests only

---

## Running locally

```bash
# Once: PostgreSQL on port 5436, configuration and JWT keys. quarkusDev runs inside
# each module, so it reads core/.env and core/.secrets/, not the ones in the repo root.
docker compose up -d
cp .env.example core/.env    # then set DB_URL (port 5436), DB_USER and DB_PASSWORD as in docker-compose.yml
scripts/gen-jwt-keys.sh core/.secrets/jwt

# Core with live reload (no Dev Services here: it needs the database above)
./gradlew --console=plain :core:quarkusDev

# Documentos (independent port 8081; no PostgreSQL datasource)
# Configure MP_JWT_VERIFY_PUBLICKEY_LOCATION in Documentos with the dedicated
# service public key; Core uses DOCUMENTOS_SERVICE_SIGNING_KEY_LOCATION for its
# matching PKCS#8 private key. Core rejects reuse of its user JWT RSA key,
# even if the same key material is copied to a different path.
./gradlew --console=plain :documentos:quarkusDev

# Root tasks aggregate both applications; no tests in this command
./gradlew build -x test

# Focused suites
./gradlew :core:test --tests '*ComparacionPublicadosTest'   # motor frente a diez documentos publicados (plans/048)
./gradlew :core:test
./gradlew :documentos:test
./gradlew test
bash scripts/check-document-contract.sh
bash scripts/test-check-document-contract.sh   # fixtures for the guard itself
```

### Cuentas de prueba, catálogo y proyectos de ejemplo

Una base nueva no trae cuentas, insumos, plantillas ni proyectos. Se cargan aparte, una vez, con las migraciones ya
aplicadas (Core las aplica al arrancar):

```bash
scripts/cuentas-de-prueba.sh docker exec -i <contenedor> psql -U <usuario> -d <base>
scripts/cargar-catalogo.sh docker exec -i <contenedor> psql -U <usuario> -d <base>
scripts/cargar-ejemplos.sh admin@uce.edu.ec docker exec -i <contenedor> psql -U <usuario> -d <base>
```

Vale cualquier orden que llegue a `psql` (local, `docker exec -i`, `kubectl exec -i`). Repetirlos no duplica nada. El
catálogo (tres bases centrales y las plantillas de APU) sirve sin los ejemplos; los ejemplos necesitan el catálogo.
Contraseñas y contenido en [`docs/04`](docs/04-SEED-ESCENARIOS.md).

Una base creada con las migraciones V001–V036 no arranca: hay que crearla de nuevo
([`plans/059`](plans/059-esquema-limpio-y-datos-aparte.md)).

## Internal document boundary

Documentos accepts only the signed Core service JWT and versioned projections
from `:documentos-contract` (`DocumentProjectionV1`, `SpecificationProjectionV1`,
`CronogramaProjectionV1`). Core populates `snapshot.apuRender` with ordered rows
and reconciled printable amounts before transport; Documentos must not pair
motor rows or recompute prices. Core's transport limits serialized requests to
8 MiB and responses to 64 MiB (`DocumentosLimites`); Documentos rejects bodies
over 8 MiB. Configure `DOCUMENTOS_BASE_URL` (no default),
`DOCUMENTOS_SERVICE_SIGNING_KEY_LOCATION` (a dedicated RSA key) and
`DOCUMENTOS_TIMEOUT` (default `PT20S`); a missing URL, key or remote response
fails closed. Documentos embeds Liberation Sans for PDF output.

**Retired in stage 05 (2026-11):** the stage 02 synchronous byte path — public
`GET /documentos/{presupuesto|apus|cronograma|especificaciones-tecnicas}/{id}`,
Core's render gateways, `DocumentosHttpClient`, the Core XLSX/PDF/MSPDI writers
and their POI/OpenPDF dependencies, and Documentos' synchronous internal render
routes. Core no longer renders documents; every download goes through the
private upload and one-use ticket below. See
[`plans/separar-en-microservicios/README.md`](plans/separar-en-microservicios/README.md).

## Internal private upload (stage 03)

`POST /internal/v1/export` accepts only the short-lived Core service JWT and an
`ExportUploadV1` containing **one** versioned budget/APU or specification
projection, a UUIDv7 `operationId`, its matching private `exports/<operationId>`
key, a 64-character lowercase hex request fingerprint and a safe filename. The
short-lived service JWT must contain the same `operationId` claim. Core's new
export transport requires HTTPS except for loopback and the exact hosts listed in
`DOCUMENTOS_ALLOWED_HTTP_HOSTS` (comma-separated, empty by default); this code check is not a substitute for deployed internal TLS or NetworkPolicy.
Documentos renders and conditionally writes to its configured private
S3 bucket (`If-None-Match: *`), then confirms object length, SHA-256 checksum
fingerprint, MIME and filename with `HeadObject` before returning internal metadata; it never
returns a public S3 URL. On an uncertain write, Core may call
`POST /internal/v1/export/reconcile` with the same immutable projection and key:
Documentos validates the request and confirms the existing S3 object's
fingerprint, S3-side SHA-256 checksum and size against the checksum/size
metadata written with the original Put, plus MIME and filename, without
another Put. Rendering the same PDF at another time is not byte-deterministic, so
recovery must not compare newly rendered bytes with the original object. A 412
conflict is not interpreted as success. Set `DOCUMENTOS_STORAGE_BUCKET` and configure the S3
region/identity for deployment; no implicit bucket or DevServices container is
created. Ordinary tests use fake SDK credentials. `S3PrivateObjectStoreIT` checks the
conditional write and the checksums against any real S3-compatible service; it is
skipped unless the four `S3_IT_*` variables are set. With a disposable RustFS:

```bash
docker run -d --name s3-it -p 127.0.0.1::9000 \
  -e RUSTFS_ACCESS_KEY=prueba -e RUSTFS_SECRET_KEY=prueba-secreta rustfs/rustfs:1.0.7
export S3_IT_ENDPOINT="http://$(docker port s3-it 9000)" S3_IT_BUCKET=exportaciones-it \
  S3_IT_ACCESS_KEY=prueba S3_IT_SECRET_KEY=prueba-secreta
curl -fsS --retry 10 --retry-all-errors --retry-delay 1 -X PUT --aws-sigv4 aws:amz:us-east-1:s3 \
  --user "$S3_IT_ACCESS_KEY:$S3_IT_SECRET_KEY" "$S3_IT_ENDPOINT/$S3_IT_BUCKET"   # create the bucket
./gradlew :documentos:test --rerun --tests '*S3PrivateObjectStoreIT'
docker rm -f -v s3-it
```

This does not establish production IAM, TLS, retention or public download behavior.
Core's private object reader is a separate, read-only S3 client. Configure
`CORE_STORAGE_BUCKET` with the **same private bucket** only when the Core
identity has `GetObject` permission; absent configuration fails closed. The
reader bounds bytes to the confirmed size (at most 64 MiB) and verifies SHA-256.
`GET /api/v1/documentos/descargas/{ticket}` consumes a Core-issued one-use
capability before any private read, then returns the verified bytes with
`Cache-Control: no-store` and `Referrer-Policy: no-referrer` even on 404/500.
A failed S3 read never restores a ticket. This local route does not prove
deployment IAM or ingress ticket-path redaction.

The authenticated `POST /api/v1/documentos/{presupuesto|apus|especificaciones-tecnicas}/{presupuestoId}/exportaciones`
accepts JSON (`formato` plus only the relevant options) and a UUIDv7
`Idempotency-Key`. A confirmed export returns JSON with `operationId`, a
relative Core `downloadUrl`, expiration timestamps, filename, MIME, byte count,
SHA-256, and capture warnings. Repeat the POST with the same key and unchanged
request/revision to issue another one-use ticket without uploading again; a
conflicting key returns 409. An uncertain upload is reconciled against the
original object's HEAD metadata before confirmation. The POST body is capped
at 8 MiB, and duplicate JSON members are rejected. Only specifications (and cronograma) record
the export audit event. These are local application behaviors, **not**
evidence of real IAM/TLS or browser access. The legacy
byte GETs were retired in stage 05; the React frontend uses only the POST.
Cronograma has its own `POST /api/v1/documentos/cronograma/{presupuestoId}/exportaciones`
(stage 04, XLSX/PDF A4·A3/MSPDI XML), which records `documento.exportado` and
returns stale-schedule notices in `warnings`. For cross-origin
browser requests, configure `CORS_ORIGINS` to the trusted frontend origin;
Core's CORS preflight allows `Authorization`, `Content-Type`, and
`Idempotency-Key` without allowing unconfigured origins. Local preflight tests
do not prove the deployed ingress/TLS configuration.

**Retention.** Core stops serving a file exactly 24 hours after its upload: an expired
ticket answers 404, and repeating the same `Idempotency-Key` answers 409
`exportacion-expirada`. This repository never deletes objects. Physical deletion
happens later, through an expiration rule of the storage (RustFS: 1 day, prefix
`exports/`) configured in `thesis-deploy`. If the object is already gone when a valid
ticket is used, Core answers 404. No application identity needs `s3:DeleteObject`: Core
needs only `s3:GetObject`; Documentos needs `s3:PutObject` and `s3:GetObject` (for `HEAD`).

## Correo

Por defecto (`MAIL_MODE=log`) los correos no se envían: en dev/test el token se
imprime en el log; en producción solo se registra el destinatario enmascarado.
Para enviar por SMTP defina en `core/.env` `MAIL_MODE=smtp`, `QUARKUS_MAILER_HOST`,
`_PORT`, `_USERNAME`, `_PASSWORD`, `_FROM`, `_START_TLS` y
`APP_FRONTEND_BASE_URL` (ver `.env.example`). Los correos son texto plano.

## Formatting & lint

The build uses **Spotless** (palantir-java-format) for Java style and
`-Xlint:all` for javac warnings. Run before committing:

```bash
# Format all Java in place (main + tests)
./gradlew spotlessApply

# Check only (also runs automatically as part of `./gradlew build` / `check`)
./gradlew spotlessCheck
```

If `spotlessCheck` fails in CI, run `spotlessApply` and re-commit.

Endpoints in dev:
- `/q/health` — combined health (`/q/health/live`, `/q/health/ready`)
- `/q/metrics` — Prometheus metrics
- `/q/openapi` — OpenAPI 3 YAML
- `/q/swagger-ui/` — interactive API docs
- `/api/v1/auth/*`, `/api/v1/perfil/*` — auth surface

Environment variables (see `.env.example`):
- `DB_URL`, `DB_USER`, `DB_PASSWORD` — Postgres connection (dev/prod)
- `JWT_PRIVATE_KEY_LOCATION`, `JWT_PUBLIC_KEY_LOCATION`, `JWT_ISSUER`
  — JWT keys (dev: `core/.secrets/jwt/`, see above; prod: Kubernetes
  Secret montado en `/etc/propuestas/jwt/`)
- `SEED_ADMIN_PASSWORD` — at startup, replaces the public password of `admin@uce.edu.ec`, created by
  `scripts/cuentas-de-prueba.sh`. In prod, no SUPER_ADMIN can log in or refresh with a public test
  password (403 `clave-publica`); John and Ana may keep theirs

## Contenedor y CI

![CI](https://github.com/emil2245/thesis-back-quarkus/actions/workflows/ci.yml/badge.svg)

Imagen OCI multi-stage (Gradle + Java 25 en el build, runtime UBI9 OpenJDK 25 (x86-64-v2: se mantiene por compatibilidad; UBI10 exige x86-64-v3, motivo histórico en el plan 031), usuario 185):

```bash
podman build -f core/src/main/docker/Dockerfile -t propuestas-core:dev .
podman build -f documentos/src/main/docker/Dockerfile -t propuestas-documentos:dev .
scripts/gen-jwt-keys.sh /tmp/jwt && chmod 644 /tmp/jwt/*   # solo para pruebas locales
podman run --rm --network host --read-only --tmpfs /tmp \
  -v /tmp/jwt:/etc/propuestas/jwt:ro,Z \
  -e DB_URL=jdbc:postgresql://localhost:5436/propuestas -e DB_USER=postgres -e DB_PASSWORD=postgres \
  propuestas-core:dev
```

Puertos en prod: Core `8080` (API, `/api/v1`), Documentos `8081` (interno) y, en ambos, `9000` (gestión: `/q/health/{live,ready,started}`, `/q/metrics`). Los dos escriben sus registros en JSON. Documentos publica además el timer `documentos_generacion_seconds`, con las etiquetas `documento`, `formato` y `resultado`; no incluye la subida a S3.

Las variables de la exportación (`DOCUMENTOS_*`, `CORE_STORAGE_BUCKET`) están en las secciones anteriores.

| Variable | Uso |
|---|---|
| `DB_URL`, `DB_USER`, `DB_PASSWORD` | Conexion PostgreSQL |
| `JWT_PRIVATE_KEY_LOCATION`, `JWT_PUBLIC_KEY_LOCATION` | Claves JWT (default `file:/etc/propuestas/jwt/*.pem`) |
| `JWT_ISSUER` | Issuer de firma y verificacion |
| `CORS_ORIGINS` | Origenes permitidos (lista separada por comas) |
| `SEED_ADMIN_PASSWORD` | Reemplaza la clave pública de `admin@uce.edu.ec`; con la pública, un administrador no entra |

CI (`.github/workflows/ci.yml`): en cada push/PR ejecuta `./gradlew build` (Spotless + tests de ambas aplicaciones) y las comprobaciones de límites de `scripts/`, construye las dos imágenes y las escanea con Trivy (solo reporte). Las imágenes no se publican desde este repo.

---

## Repo layout

```
build.gradle.kts                  # Root aggregate build/check/test/Spotless
core/build.gradle.kts             # Existing API, PostgreSQL, Flyway and domain
core/src/main/java/ec/uce/propuestas/
├── common/        # RestApplication, ErrorPayload, GlobalExceptionMapper
├── usuario/       # Auth, JWT, audit and roles
├── proyecto/  insumo/  apu/  plantilla/  presupuesto/  cronograma/   # Domain modules
├── recalculo/     # Write-through recalculation on top of the motor
├── documento/     # Preflight, POST exportaciones and download ticket
└── motor/         # Pure Java calculation engine
core/src/main/resources/
├── application.yml
└── db/migration/   # Only Core owns schema migrations
core/src/test/     # Existing resource and domain test suites
documentos/build.gradle.kts       # Separate Quarkus app, no DB/Flyway
documentos/src/main/resources/application.yml  # Port 8081
documentos/src/test/            # Separate startup and contract tests
documentos-contract/             # Typed projections shared by both applications
plans/                           # Implementation plans
semillas/                        # Catalog and example projects (scripts/cargar-*.sh), generated from semillas/datos/; not in the image
```

---

## Status

I-01 … I-11 are technically done (auth, motor, APU, presupuesto, cronograma, document
export, Super-Admin panel); I-12 (final validation, hardening, SUS `n ≥ 5`) is not yet
planned and SUS pilot 1–2 is pending. Per-route status and open items:
[`plans/README.md`](plans/README.md).

---

## Where to look when

- **"How does X in the domain work?"** → `../thesis-docs/plan/domain/`
- **"How does the API expose Y?"** → `../thesis-docs/plan/architecture/07-api-contract.md`
- **"What migration adds table Z?"** → `core/src/main/resources/db/migration/`
- **"What plan produced this file?"** → `plans/<NNN>-*.md`; executed plans live only in the git history
- **"How do I run tests locally?"** → `./gradlew test` (needs Docker)

For AI-assisted development: [`CLAUDE.md`](CLAUDE.md).
