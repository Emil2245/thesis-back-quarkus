# `api/bruno/` — Colecciones Bruno del backend

Colecciones HTTP ejecutables contra el backend en
`http://localhost:8080/api/v1` con la [CLI de Bruno](https://www.usebruno.com/).
Cada carpeta agrupa los casos de un módulo / iteración; los archivos
compartidos viven en `environments/dev.bru` (variables runtime + credenciales
de las cuentas de `scripts/cuentas-de-prueba.sh`).

## Estado de las colecciones

| Carpeta | Iteración | Módulo | Estado | Cómo correrla |
|---|---|---|---|---|
| [`01-auth-registro`](01-auth-registro/) | I-01/I-02 | `auth` | legacy | no se mantiene — ver [`04-perfil`](04-perfil/) y helpers de cada plan |
| [`02-auth-login`](02-auth-login/) | I-01/I-02 | `auth` | legacy | no se mantiene — los helpers de cada plan ya hacen login |
| [`03-auth-password-reset`](03-auth-password-reset/) | I-01/I-02 | `auth` | legacy | no se mantiene — los planes I-06 cubren reset |
| [`04-perfil`](04-perfil/) | I-01/I-02 | `auth` | legacy | no se mantiene — los planes I-06 cubren perfil |
| [`05-salud-checks`](05-salud-checks/) | I-01/I-02 | ops | legacy | smoke tests de `/q/health` |
| [`06-proyecto`](06-proyecto/) | I-03 | `proyecto` | activa | Plan 009 + Plan 07 — flujo CRUD de proyectos |
| [`07-insumo`](07-insumo/) | I-04 | `insumo` | activa | Plan 009 — CRUD + bases + CSV |
| [`08-apu`](08-apu/) | I-05 | `apu` | activa | Plan 011 — CRUD + filas M/N/O/P + HM; crea su propio proyecto (18 requests) |
| [`09-i02-i06`](09-i02-i06/) | I-06 + Plan 005 | `apu`/`insumo`/`plantilla`/`documento`/`presupuesto` | activa | Plan 08 + búsqueda FTS, lote de plantillas y owner-scope (45 requests; `TC-09-07c` DOCX por GET retirado en la etapa 05) |
| **`10-presupuesto`** | **I-07 + Plan 005** | **`presupuesto`** | **activa · 26/27 requests, 87/91 tests (2026-12-17); ver `TC-10-17` en «Limitaciones honestas»** | Esta carpeta: P-28/P-29/P-30/P-31/P-32 + APU manual completo |
| [`11-cronograma`](11-cronograma/) | I-10 | `cronograma` | activa (Plan 031 — preflight P-37) | Esta carpeta: preflight + UUIDv7 + owner-to-404 (17 requests). Las descargas `TC-31-05/06/07` por GET de bytes se retiraron en la etapa 05; la descarga va por `POST …/exportaciones` + ticket y requiere Documentos + S3 |
| [`12-admin`](12-admin/) | I-11 | panel Super-Admin | activa (Plan 040 — 16 requests) | Esta carpeta: P-38…P-42; ver la sección `12-admin/` más abajo. `TC-12-P42-01` exporta ET por `POST …/exportaciones` y requiere Documentos + S3 |

> **Nota sobre los archivos legacy 01–05:** no se borran para conservar
> auditoría; los planes I-06+I-07 (`06-proyecto/`, `07-insumo/`, `08-apu/`,
> `09-i02-i06/`, `10-presupuesto/`) son los que cubren los flujos vigentes.

## Cómo correr una colección

1. Levantar el backend:
   ```bash
   ./gradlew --console=plain :core:quarkusDev
   ```
   Esperar a que arranque (mensaje `Listening on: http://localhost:8080`).
   La primera vez, crear las cuentas y cargar el catálogo, que las colecciones `07` a `12` usan:
   ```bash
   scripts/cuentas-de-prueba.sh psql -h localhost -U <usuario> -d <base>
   scripts/cargar-ejemplos.sh admin@uce.edu.ec psql -h localhost -U <usuario> -d <base>
   ```
2. Desde la raíz del repositorio, ejecutar la colección con el environment `dev`
   (`environments/dev.bru`):
   ```bash
   ( cd api/bruno && bru run 10-presupuesto/ --env dev )
   ```
3. Respetar el **orden secuencial** — los casos `00a…00e` son
   *helpers* que capturan tokens/UUIDv7 en variables runtime que los casos
   posteriores consumen.

### Contra el clúster k3d

`environments/k3d.bru` apunta a `http://propuestas.localhost:8090/api/v1` y no
guarda claves: las lee del proceso (`BRU_U1_PASSWORD`, `BRU_U2_PASSWORD`,
`BRU_ADMIN_PASSWORD` y los tokens de correo `BRU_U1_TOKEN_VERIFICACION`,
`BRU_U2_TOKEN_VERIFICACION`, `BRU_U1_TOKEN_RESET`). El script
`tests/bruno.sh` del repositorio de despliegue lo prepara todo: base de datos
desechable, un pod de Core temporal, cuentas nuevas y tokens leídos de Mailpit.

Fallos conocidos que no se corrigieron en la colección (corrida 2026-12-17):

- Carpetas `01`–`04` (legado): suponen cuentas sembradas fijas, un enfriamiento
  de reenvío sobre cuentas ya verificadas y la invalidación del JWT de acceso
  tras el logout; el sistema no hace ninguna de las tres cosas y el contrato no
  las exige.
- Carpeta `05`: usa `http://localhost:8080/q/...`; en k3d `/q` no se publica.
- `TC-06-06`, `TC-09-01b` y `TC-10-17`: el sistema exige `PUT /proyectos/{id}/ci`
  y activar el CI individual; el contrato aún describe el modo anterior.
- Los bloques multipart deben declarar `body: multipartForm` y rutas
  `@file(...)` relativas a la raíz de la colección.

## `09-i02-i06/` — Plan 005 / búsqueda, lote y detalle de plantillas

La colección conserva los journeys previos de I-06 y añade, sin crear una
colección paralela, los casos del Plan 005:

- `TC-09-12` / `TC-09-13`: primera página vacía, búsqueda sin tilde, ranking por peso A/B y filtros repetibles.
- `TC-09-02-0` y `TC-09-10-0`: crean la base personal y la plantilla de proyecto que usan `TC-09-02` y `TC-09-10`.
- `TC-09-14`: detalle existente de una plantilla SISTEMA.
- `TC-09-11c`–`TC-09-11e`: presupuesto y capítulo de preparación propios, sin reutilizar otro cronograma.
- `TC-09-15` / `TC-09-16`: captura de la última hoja y lote simple con destino implícito.
- `TC-09-17`: lote mixto SISTEMA + PERSONAL propia con advertencias no bloqueantes.
- `TC-09-18` / `TC-09-20`: rollback identificado y validación de duplicados.
- `TC-09-19` / `TC-09-21`: owner-to-404 del lote y del detalle PERSONAL.

Los casos derivan UUIDv7 de respuestas previas o usan únicamente el UUIDv7
SISTEMA de `semillas/00-catalogo-apu.sql`; los lotes operan sobre el presupuesto nuevo capturado por
`TC-09-11c`; no exponen BIGINT internos ni sustituyen los endpoints legados
de listado/detalle.

## `10-presupuesto/` — Plan 025 + Plan 005 / I-07

Cubre los procesos canónicos **P-28 (capítulos), P-29 (rubros), P-30
(resumen), P-31 (versiones) y P-32 (validación de integridad)** del módulo
`presupuesto` contra una base Postgres local con las cuentas de prueba
y refrescada entre corridas.

### Orden de ejecución

```
TC-10-00a  Login titular John Doe                      (helper)
TC-10-00b  Login titular ajeno Ana de Armas            (helper)
TC-10-00c  Crear proyecto propio BORRADOR              (helper)
TC-10-00d  Capturar presupuesto v1 vigente auto-creado (helper)
TC-10-00e  Crear APU vacío sin plantilla               (helper)
─────────
TC-10-01   Leer árbol completo P-28/P-29 (read model)
TC-10-02a  Crear capítulo raíz P-28
TC-10-02b  Crear subcapítulo bajo el raíz
TC-10-02c  Mover subcapítulo a raíz (renumeración atómica)
TC-10-02d  Eliminar subcapítulo (cascade)
TC-10-03   Crear rubro P-29 (1:1 con APU)
TC-10-04   Intentar duplicar APU en otro rubro → 409 D-09
TC-10-05   Editar cantidad del rubro P-29
TC-10-06   Resumen por componente P-30 (incluye costoIndirecto)
TC-10-07   Crear versión v2 vía deep copy P-31
TC-10-08   Marcar v2 como vigente P-31
TC-10-09   Comparar v1 vs v2 P-31 (lado a lado)
TC-10-10   Eliminar v1 (no vigente) → 204
TC-10-11   Intentar eliminar v2 (vigente) → 409
─────────
TC-10-12   Validación P-32 sobre v2 (PU=0 + sin actividad)
TC-10-13   UUIDv4 → 400 validacion
TC-10-14   UUIDv7 inexistente → 404
TC-10-15   Caller ajeno → 404 (RNF-05)
TC-10-16   Crear insumo para el flujo manual (helper)
TC-10-17   Crear APU manual completo atómico
TC-10-18   Campos server-authored → 400
TC-10-19   APU manual sobre versión ajena → 404
```

> **Conteo total: 27 requests** (9 helpers/casos de preparación + 18
> casos temáticos, incluyendo los cuatro journeys del Plan 005). El
> número es mayor que el "~6–8" del plan original porque HTTP no se
> puede comprimir sin saltarse contratos — cada mutación verifica su
> respuesta independientemente (P-28 se desglosa en 4 sub-casos:
> crear raíz / crear subcapítulo / mover / eliminar). La secuencia
> total debe medirse contra el backend local; no se fija un SLO nuevo.

### Pre-requisitos

- `john@uce.edu.ec` y `ana@gmail.com` deben existir en la BD
  con la password `User123123`, y `admin@uce.edu.ec` / `admin` como
  SUPER_ADMIN (`scripts/cuentas-de-prueba.sh`). Si el backend arrancó con
  `SEED_*_PASSWORD` esas claves ya no sirven, y en perfil prod la del
  administrador tampoco:
  pasar las vigentes con `--env-var` (`u1Password`, `u2Password`,
  `adminPassword`). Con claves incorrectas `00a`/`00b` devuelven 401 (403 si
  la cuenta está desactivada) y los casos autenticados fallan en cascada.
- Postgres con todas las migraciones aplicadas (Flyway corre al arrancar
  Quarkus).
- **BD limpia (desechable) por corrida.** Los nombres y códigos de la
  colección son **deterministas** (`Plan025 demo`, `P-2026-P25`,
  `APU-P25-VACIO-01`): no hay sufijos aleatorios. Sobre una BD reutilizada,
  un segundo pase puede colisionar en `codigo`; el rerun limpio
  (reiniciar Postgres / Dev Services fresco) es un pre-requisito, no una
  propiedad de los casos.
- `environments/dev.bru` debe permanecer **sin comentarios**: el parser de
  environments de Bruno CLI 4.1 los rechaza. Documentar el propósito de
  cada variable en este README, no en el `.bru`.

### Variables runtime capturadas

Las variables `p25*` y `p05*` se declaran en `environments/dev.bru` (no en
`10-presupuesto/environments/` — Bruno carga el environment
compartido) y se capturan en runtime por los helpers:

| Variable | La captura | La consume |
|---|---|---|
| `p25ProyectoId` | TC-10-00c | TC-10-00d, TC-10-07 |
| `p25PresupuestoId` | TC-10-00d | TC-10-01, 02a, 02b, 02c, 02d, 03, 04, 05, 06, 07, 09, 10 |
| `p25CapituloRaizId` | TC-10-02a | TC-10-02c, 03, 04, 05 |
| `p25SubcapituloId` | TC-10-02b | TC-10-02c, 02d |
| `p25ApuVacioId` | TC-10-00e | TC-10-03, 04 |
| `p25RubroId` | TC-10-03 | TC-10-05 (v1 only; v2 tiene UUID fresco tras deep copy, ver TC-10-12 docs) |
| `p25V2Id` | TC-10-07 | TC-10-08, 09, 11, 12, 15 |
| `p25InexistenteV7` | fija en `dev.bru` | TC-10-14 |
| `p05PresupuestoId` | TC-09-11c | TC-09-11d, 11e, 09-16–09-20 |
| `p05CapituloRaizId` | TC-09-11d | TC-09-11e |
| `p05CapituloHojaId` | TC-09-11e | TC-09-17 |
| `p05CapituloHojaItem` | TC-09-11e | TC-09-16 |
| `p05ManualInsumoId` | TC-10-16 | TC-10-17, 10-18, 10-19 |
| `p05ManualApuId` | TC-10-17 | diagnóstico posterior |

> **Cómo se assertan las capturas:** Bruno interpola las plantillas
> `{{var}}` **antes** de ejecutar `script:post-response`, así que el
> propio request que captura una variable no puede verificarla vía
> `expect("{{var}}")` (vería el valor previo, p. ej. `empty`). Cada
> request que captura assertea contra `res.body` (o recomputa el valor
> desde el árbol de la respuesta) y deja `bru.setVar` sólo para
> propagar el valor a los requests posteriores; ahí sí `{{var}}` ya
> está resuelto.

### Rerun y limpieza

- La colección es **autocontenida**: crea su propio proyecto + árbol +
  versiones, sin depender de los proyectos de `semillas/`. No es
  **idempotente**: con valores deterministas, repetirla contra la misma
  BD reutiliza códigos ya insertados. Cada corrida parte de una BD
  limpia/desechable.
- **No hay limpieza explícita**: las versiones, capítulos, rubros y
  APUs creados viven hasta que se borre el proyecto. Si la BD es
  compartida con otras colecciones (`06`, `09`), esto contamina
  `GET /proyectos?q=...`. Para un rerun limpio, **reiniciar Postgres**
  o apuntar a un Dev Services fresco.
- TC-10-10 elimina la versión 1; TC-10-11 confirma que v2 sigue
  vigente. Tras toda la colección quedan: 1 proyecto + 1 presupuesto
  v2 vigente + el árbol original más los APUs/rubros creados por el
  lote y el flujo manual + 0 cronograma.

### Limitaciones honestas

- TC-10-12 verifica PU=0 y sin actividad por las APIs públicas;
  `itemsCantidadCero` **no** se cubre por API porque REST P-29
  prohíbe `cantidad ≤ 0` en creación. La cobertura del caso canónico
  `cantidad=0` vive en el IT `PresupuestoValidacionResourceIT` (que
  siembra por SQL nativo).
- Los casos negativos (TC-10-13/14/15 y TC-10-18/19) usan UUIDs
  estáticos o capturados — no requieren BIGINT ni mutaciones ocultas.
- **TC-10-17 falla hoy** con 409 `ci-individual-deshabilitado`: envía
  `porcentajeIndirecto` y los proyectos nuevos no admiten CI por APU.
  Falta corregir el caso.
- TC-10-16/17 cubren el flujo manual completo del Plan 005: el helper
  deriva el insumo desde la respuesta 201 y el POST agregado deriva el APU
  y rubro desde su respuesta 201.
- TC-10-15 (caller ajeno) usa `p25V2Id` (presupuesto vigente de
  John); Ana no es owner → 404. Esta es la asimetría correcta con
  `09-i02-i06/TC-09-11b-recurso-ajeno-404.bru`.

### Referencias

- [`plans/README.md`](../../plans/README.md) — estado por plan.

## `12-admin/` — Plan 040

Colección autocontenida de 16 requests en seis grupos: helpers `TC-12-00a..00e`, P-38, P-39, P-40, P-41 y P-42. Ejecutar secuencialmente con `( cd api/bruno && bru run 12-admin/ --env dev )` contra PostgreSQL 18 limpio + fast-jar y Flyway aplicado. Medición 2026-09-09: 16/16 requests y 27/27 tests JS, 0 fallos/errores/skips; reporter assertions 0/0 porque usa `tests {}` JS. Desde la etapa 05 (2026-11) `TC-12-P42-01` produce `documento.exportado` con `POST /documentos/especificaciones-tecnicas/{id}/exportaciones` (Idempotency-Key UUIDv7) en lugar del GET de bytes retirado; necesita Core + Documentos + un S3 privado. Ese cambio no se ha ejecutado contra un stack vivo. Usa `auth: inherit` en `folder.bru` y el environment compartido `environments/dev.bru`, sin comentarios.

Variables runtime: `p38UsuarioId`, `p39BaseId`, `p40ProyectoId`, `p40PresupuestoId`, `p40ApuId`, `p41ProyectoNuevoId` y `p41ProyectoViejoId`. Los helpers de login usan las variables seeded `u1*`/`u2*`; `adminEmail` y `adminPassword` ya traen el valor sembrado en `environments/dev.bru` (overridable con `--env-var`); `admin_access_token` se obtiene en `TC-12-00a`. Los IDs `p38*`, `p39*` y `p42*` se asignan con `bru.setVar` durante la ejecución y no necesitan declararse previamente en `dev.bru`.

`scripts/cuentas-de-prueba.sh` crea la cuenta SUPER_ADMIN de prueba `admin@uce.edu.ec` (contraseña solo-dev documentada en `docs/04-SEED-ESCENARIOS.md`); `dev.bru` ya la usa por defecto. Si las variables admin están vacías, `TC-12-00a` falla explícitamente con 401 y las requests admin no deben considerarse ejecutadas. La colección no es idempotente: usar una BD desechable por corrida.
