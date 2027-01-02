# CLAUDE.md — guidance for AI sessions in `thesis-back-quarkus`

Read this before touching anything. Terse on purpose; every line pays rent.

## What this repo is

Quarkus backend for a thesis project — a SERCOP propuestas técnico-económicas
platform. See [`README.md`](README.md) for the human overview.

## The One Rule

**All design decisions live in `../thesis-docs/`.** This repo *implements*
those decisions; it does not re-decide them. Before proposing an approach,
find the relevant file in `../thesis-docs/plan/` and follow it. If the docs
are wrong, fix the docs *and* the code in the same change — never diverge
silently.

Canonical files (memorize these paths):
- `../thesis-docs/CLAUDE.md` — project-wide guidance for the docs repo
- `../thesis-docs/PROJECT_SPEC.md` — scope, out-of-scope, methodology
- `../thesis-docs/plan/architecture/06-database-schema.md` — DDL, canonical
- `../thesis-docs/plan/architecture/07-api-contract.md` — REST contract
- `../thesis-docs/plan/architecture/08-codebase-design.md` — module map + deep-module discipline
- `../thesis-docs/plan/domain/02-data-model.md` — **motor de cálculo formulas §16 are non-negotiable**
- `../thesis-docs/plan/roadmap/01-plan-iteraciones-xp.md` — iteration order + hitos + TC/GM/CHK ids
- `../thesis-docs/plan/quality/02-catalogo-pruebas.md` — test-case catalog and golden masters
- `../thesis-docs/plan/design/03-procesos-detalle.md` — process detail + `§J` decisions (D-01…D-13)

## Domain vocabulary — always Spanish

Do NOT invent English translations. The following terms are canonical:

| Term | Meaning |
|---|---|
| `insumo` | material / labor / equipment / transport input |
| `APU` | Análisis de Precios Unitarios — unit-price analysis |
| `presupuesto` | budget (versioned; one `es_vigente` per project) |
| `capitulo` | budget chapter (recursive tree, no depth limit) |
| `rubro` | budget line item (1:1 with an APU, per version) |
| `cronograma` | execution schedule (1:1 with presupuesto) |
| `firmante` | signer (CONSOLIDADO / APROBADO roles) |
| `HM` / `herramienta menor` | minor tools row in EQUIPO section |
| `base_insumos` | insumo catalog (CENTRAL, PERSONAL or PROYECTO scope). Each project has exactly one, created with it (`ux_base_insumos_proyecto`) |
| `plantilla_apu` | APU template (SISTEMA or PERSONAL) |
| `descuento` | **Retirado por APU** (Plan 015). **FORMA 1** (descuento global: mutación de las columnas base de los insumos elegibles copiados a la base PROYECTO; MO exenta): **no implementada** — solo existen los parámetros `parametros_sistema.rango_descuento_min/max`; trabajo futuro. **FORMA 2** (edición atómica de un insumo ya PROYECTO): operativa. |
| `FORMA 1` / `FORMA 2` | mutually exclusive — FORMA 1 = mutación global de la base PROYECTO con MO exenta (**no implementada**, trabajo futuro); FORMA 2 = edición atómica de un insumo ya PROYECTO (`InsumoCrudService.editar` sobre base PROYECTO). Nunca “monto absoluto”. |
| `%CI` / `porcentaje_indirecto` | indirect-cost percentage |
| `CD`, `CD_ajustado`, `CI`, `CT` | `CD` costo directo; `CI = CD × %CI` indirecto; `CT = CD + CI` total. `CD_ajustado` es solo sinónimo interno de `CD` (el campo `costoDirectoAjustado` y `cdAjustado` de `ApuCalculoResumen` se retiraron en Plan 015). |

Two roles only: `USUARIO`, `SUPER_ADMIN`. No third role. No middleware roles.

## Numeric precision — load-bearing for the thesis

- `NUMERIC(14,6)` — monetary values (BigDecimal scale 6)
- `NUMERIC(7,6)` — % de indirecto y de herramienta menor (0.127998 = 12.7998 %);
  `PorcentajeConverter` los devuelve con 4 decimales si no necesitan más. `NUMERIC(5,4)`
  — los demás porcentajes (0.1800 = 18%)
- `NUMERIC(12,6)` — quantities
- `NUMERIC(10,6)` — rendimiento (h/unit)
- `NUMERIC(11,8)` — peso_ponderado (%); los avances del cronograma llevan también 8
  decimales (`EscalaAvance`, [`plans/047`](plans/047-cronograma-oficial.md))
- **Regla de redondeo del motor** ([`plans/048`](plans/048-redondeo-configurable.md),
  2026-12-22): la elige cada proyecto. `ReglaRedondeo` dice con cuántos decimales se
  cierra cada uno de los siete pasos (costo hora, fila y herramienta menor, subtotales,
  costo directo, costo indirecto, precio unitario y renglón): nulo = sin redondear, o de
  2 a 5. `empates` decide un 5 exacto: `HALF_UP` (por defecto) o `HALF_EVEN`. Cada paso
  se redondea una vez y el siguiente usa el valor redondeado; lo demás sigue exacto y
  solo baja a 6 decimales al guardar. Columnas `redondeo_*` de `parametros_proyecto`.
- **Regla por defecto** ([`plans/046`](plans/046-redondeo-oficial.md)): fila, herramienta
  menor, costo indirecto y precio a **2 decimales HALF_UP**; el resto sin redondear. Es la
  de Tulcán. Los perfiles con nombre están en `PerfilRedondeo`; el nombre se deduce y no
  se guarda. Los parámetros pasan al motor solo por `ParametrosProyecto.paraMotor()`.
- `Rubro.precioUnitario` = `APU.precioUnitario` (`ApuCalculado.precioUnitario()`), sin
  volver a redondear. Ya **no** es siempre el costo total.
  `precioTotal = cantidad × precioUnitario` a escala 6 (`NUMERIC(14,6)`).
  Capítulos y total suman esos importes; el total se redondea a 2 decimales
  **solo al imprimir**. Redondear cada renglón daría en Tulcán 395 115.36 en lugar del
  395 115.32 publicado. En `motor/` todo redondeo de un costo pasa por
  `ReglaRedondeo.redondear`; otro `.setScale(...)` solo vale para llevar a escala 6.
- **% de herramienta menor:** el del proyecto, con override nullable por APU
  (`apu.porcentaje_herramienta_menor`).
- **Display config** se rige por la config global `app.display.precision`
  (default 2, env `DISPLAY_PRECISION`) y `app.display.precision-porcentaje`
  (default 4, env `DISPLAY_PRECISION_PORCENTAJE`); endpoint público
  `GET /api/v1/config/display` → `{precisionDinero, precisionPorcentaje}`.
  Aplicado únicamente en la capa de presentación/export. La BD nunca
  redondea a 2 dp.

BigDecimal only. `double` and `float` are banned in `motor/`:
```bash
grep -r 'double\|float' core/src/main/java/ec/uce/propuestas/motor/    # must return zero hits
```

## Business rule reference (D-01 … D-13, from `design/03-procesos-detalle.md §J`)

Authoritative decisions. Do not restate. Look up when in doubt:

| ID | Rule |
|---|---|
| D-01 | Password ≥8 chars, ≥1 letter, ≥1 number. Email-verify token TTL **24h**. Reenvío cooldown **60s**. |
| D-02 | JWT access token **60 min**. Refresh token **30 days** if "recordar sesión" true, else browser-session only. |
| D-03 | Password change → revoke ALL refresh tokens. Email change → re-verify new email; account operable on old email until verified. |
| D-08 | Superada (N04 §2; no-links, Plan 014): un APU nunca referencia a otro. |
| D-09 | Rubro ↔ APU is 1:1 per presupuesto version (UNIQUE constraint on `rubro.apu_id`). |
| D-11 | Super-Admin invitation token TTL **72h**. Never temporary passwords. |
| D-12 | Central `base_insumos` are ARCHIVED (`archivada=true`), never deleted. Only exception to the no-soft-delete rule. |
| D-13 | `log_actividad.evento` is a closed catalog. Never PII in `detalle`. |

## Motor de cálculo — the highest-stakes code

Lives in `core/src/main/java/ec/uce/propuestas/motor/`. Contract:

- **No framework.** No `@Inject`, no `@ApplicationScoped`, no Panache, no
  logging framework. Pure Java, `BigDecimal`, JDK only.
- **Two entry points on `Motor`**:
  - `Motor.calcularApu(ApuSnapshot, ParametrosCalculo) → ApuCalculado`
  - `Motor.consolidar(VersionSnapshot) → VersionCalculada`
- **Internal helpers under `motor/internal/`** are package-private. Never
  test them directly. Test through the public interface only.
- **Golden Masters** (`GM-01`…`GM-25`) are the acceptance test. Any GM
  failing → real bug. Do NOT add tolerance, do NOT adjust expected values.

**Current motor status** (Plan 014, cierre parcial USER-DECIDED 2026-08-28; Plan 015, 2026-09-01):
desde el plan 048 (2026-12-22) el redondeo lo elige cada proyecto. La regla por defecto es la del
plan 046, cada costo a 2 decimales HALF_UP, como en los documentos publicados del proceso COTO-CSB-TU-2025-001: 309/309 APU y el total 395 115.32
coinciden, sin tolerancias ni residuales (GM-19, GM-20 y GM-21 en verde). Plan 015 retiró el descuento por APU:
`ParametrosCalculo.porcentajeDescuento` y `ApuCalculado.costoDirectoAjustado` ya no
existen y la aritmética es `CI = CD × %CI`, `CT = CD + CI`. `@Digits` solo en los campos
monetarios de DTO del catálogo cerrado (`ApuDetallePatchRequest.precioOverride`,
`InsumoCrearRequest.precioUnitario`, `InsumoEditarRequest.precioUnitario`); nunca en
campos de entidad, cantidades, rendimientos ni porcentajes. Un precio escrito a mano admite
2 decimales; el CSV conserva 6, y al editar se acepta un precio guardado con más de 2 solo si
no cambia (`common/ReglaPrecio`).

**Baseline del motor:** todo en verde y 1 omitido (GM-24 `@Disabled`, fixture EMELNORTE
upstream). Desde el plan 046 no hay rojos aceptados: un GM en rojo es un error.
`ComparacionPublicadosTest` compara el motor con otros diez documentos publicados. Los APU que no
coinciden están en su `esperado.json`; falla si la lista cambia, a peor o a mejor. No editar ese
archivo para que cuadre.

**Módulos construidos sobre el motor** (detalle por plan en el historial git y en
`plans/README.md`; los conteos de tests se miden, no se citan aquí):

| Módulo / paquete (`ec.uce.propuestas.…`) | Planes | Invariantes vigentes |
|---|---|---|
| `recalculo` | 020, 053, 054, 065 | Interfaz `recalcular(Alcance)` con `Alcance = Version \| Apu \| Insumo` (sealed). `Motor` se invoca **estáticamente, nunca por CDI**. `VersionSnapshotBuilder` queda en `recalculo/internal` (no es seam). Cada mutación de presupuesto cierra con `recalcular(new Alcance.Version(id))` tras `flush()`. Orden de los bloqueos: proyecto antes de leer, presupuestos por id y actividades ([`plans/053`](plans/053-edicion-simultanea-e-insumos-de-plantilla.md)). Lee en bloque y escribe solo lo que cambia: ninguna consulta dentro de un bucle de APU ([`plans/054`](plans/054-velocidad-con-proyectos-grandes.md)). Quien cambia muchos insumos (el CSV) llama una sola vez a `recalcularInsumos`. |
| `presupuesto` (`dto`, `resource`, `service`) | 021–025, 054 | `ProyectoService.crear` auto-crea `presupuesto(version=1, es_vigente=true)` en la misma transacción. Capítulos: numeración jerárquica en backend, renumeración atómica en dos pasadas (aparcar con prefijo `~<id>` + `flush()`, luego asignar) por `UNIQUE (presupuesto_id, item)`. Rubros: D-09, cantidad > 0 al editarlos; 0 solo en los que nacen al copiar una estructura; su `item` lo calcula solo `NumeracionRubros`, después de los subcapítulos directos ([`plans/049`](plans/049-numeracion-rubros-y-subcapitulos.md)). `totalGeneral` sale de `presupuesto.total` (incluye CI y rounding de frontera). Resumen P-30: `costoIndirecto` es línea propia y `Σ porComponente + costoIndirecto == totalGeneral`. Versionado: deep copy transaccional con UUIDv7 frescos, lock pesimista de la fila `proyecto`, índice único parcial `ux_presupuesto_vigente`; la vigente no se elimina (409 `version-vigente-protegida`). Al borrar una versión o un proyecto salen primero los capítulos: la cascada sola depende del orden en que se crearon las FK y falla en una base restaurada ([`plans/056`](plans/056-compresion-y-borrado-restaurado.md)). Validación P-32 sin entidad JPA `Actividad`/`Cronograma` (SQL nativo acotado). Una versión se copia por SQL en `CopiaDeVersion`: una columna nueva en una tabla copiada se declara ahí ([`plans/054`](plans/054-velocidad-con-proyectos-grandes.md)). |
| `cronograma` | 026–031, 051 | Configuración, actividades/segmentos, vistas y curva S; todo recálculo escala desde el reparto de partida (`avance_partida`) y solo `RepartoAvance` cambia el avance de una actividad; preflight P-37 antes de exportar. |
| `usuario.auth` | 004 | `CuentasSembradas` reemplaza al arrancar la clave pública de `admin@uce.edu.ec` por `SEED_ADMIN_PASSWORD`. En prod, `AuthService` responde 403 `clave-publica` a todo SUPER_ADMIN con una contraseña de prueba, al entrar y al renovar (`plans/059`). Login y refresh de una cuenta inactiva → 403 `cuenta-desactivada`; `CuentaVigenteFilter` da el mismo 403 en toda ruta con `@RolesAllowed` aunque el JWT siga vigente, con una consulta por petición. Dar de baja una cuenta revoca sus refresh tokens. |
| `proyecto.ejemplo` | 055, 061 | Un ejemplo es un proyecto marcado `disponible_para_copiar` cuyo dueño es un SUPER_ADMIN activo. `GET /proyectos-ejemplo` da solo una ficha y `POST /proyectos-ejemplo/{id}/copias` lo copia con los precios vigentes de la base central; cualquier otro caso es 404. `POST /proyectos/{id}/copias` duplica uno propio con los suyos, solo para su dueño. Con `contenido: ESTRUCTURA` pasa la versión vigente con cantidades en 0 y sin cronograma. `CopiaDeProyecto` copia por SQL y no recalcula: una columna o tabla nueva del proyecto se declara ahí ([`plans/055`](plans/055-proyectos-de-ejemplo.md)). Solo se recalcula si cambió algún precio ([`plans/061`](plans/061-copiar-con-precios-vigentes-y-duplicar.md)). |
| `usuario.audit` | 033, 038, 039, 061 | `LogActividadService.emitir` es `@Transactional(MANDATORY)`; el evento D-13 se emite **solo tras éxito** y dentro de la transacción de la operación; catálogo cerrado `EventoLogActividad`; sin PII, BIGINT ni secretos en `detalle`. `proyecto.duplicado` lo emiten las dos copias de proyecto y dice de cuál viene (plan 061). |
| `usuario.admin`, `plantilla.admin`, `proyecto.admin`, bases centrales | 034–037 | Todo bajo `@RolesAllowed("SUPER_ADMIN")`. Una plantilla del sistema sale solo de un APU de un proyecto del propio administrador; cualquier otro es 404 ([`plans/063`](plans/063-quitar-plantillas-de-proyecto.md)). Invitación: token 72 h (`TokenService`) y contraseña temporal descartada tras hashear; borrar usuario con proyectos → 409 `usuario-con-proyectos-impedido`. `GET/PUT /proyectos/parametros-sistema` cambia solo proyectos nuevos (`parametros_proyecto` se materializa al crear). |
| `insumo`, `plantilla`, `apu` (búsqueda y bases) | 041–044, 050, 053, 055, 066 | Orden natural de `item` (no `ORDER BY item` de SQL; al paginar, `ItemJerarquico.ordenSql`); toda lista paginada termina su orden en una columna única; bases PERSONAL. Un insumo se reconoce por tipo, descripción y unidad (`IdentidadInsumo`), nunca solo por el código. El código se puede cambiar siempre; el tipo, solo si ningún APU ni plantilla lo usa, y el uso se cuenta con el proyecto bloqueado ([`plans/066`](plans/066-cambiar-codigo-y-tipo-de-un-insumo.md)). Al copiarlo, si el código ya es de otro, la copia lleva uno derivado, `EQ-0001 (2)`, también al copiar una base entera; el que ya estaba con otro código se omite ([`plans/053`](plans/053-edicion-simultanea-e-insumos-de-plantilla.md)). Las plantillas se arman en memoria y se guardan con `AltaEnBloque`, una sentencia por tabla; las listas no traen el contenido, el detalle sí ([`plans/055`](plans/055-proyectos-de-ejemplo.md)). |

Invariantes transversales: **owner-to-404** (RNF-05: un recurso ajeno responde 404, no 403);
**UUIDv7 en la frontera REST** (malformado o no-v7 → 400 `validacion`; el BIGINT interno
nunca sale en DTOs); errores canónicos `validacion` / `no-encontrado` / `conflicto`.

**Etapa 05 de microservicios (2026-11):** los GET de bytes de `/documentos/...`, los
*gateways* de render y los *writers* XLSX/PDF/MSPDI de Core ya no existen (sin POI/OpenPDF
en Core). La única descarga es `POST /documentos/{documento}/{id}/exportaciones` (captura
en Core → render y subida privada en Documentos → ticket de Core); `documento.exportado`
lo emite `ExportReservationService.finalizeAudit`/`finalizeCronogramaAudit`. Core no borra
objetos: deja de entregarlos a las 24 h y el borrado físico es una regla de vencimiento del
almacenamiento (ver `README.md`).

**Modelo del SERCOP de 2026** ([`plans/067`](plans/067-modelo-de-licitacion-2026.md)): el peso relativo del presupuesto
lo calcula Core en el mismo orden que el cronograma (ítem y después id). `AvisoDecimales` repite en Core lo que
`DecimalesApu` decide en Documentos: si cambia uno, cambia el otro.

**Regla de modificación del Motor:**
- **`Motor`, `internal/CalculadorFila` e `internal/Consolidador`:** no se tocan sin un plan
  propio (`plans/0NN`) que lo justifique contra documentos publicados y sin actualizar los dos
  `CLAUDE.md`. El último cambio es el
  [`plans/048`](plans/048-redondeo-configurable.md) (2026-12-22), que toma los decimales de
  la regla del proyecto. La regla por defecto no se cambia: es la que cierra Tulcán. **No** reintroducir `RoundingMode.DOWN`
  ni aflojar los golden masters.
- **Snapshots/resultados del motor:** `ApuSnapshot` y `ApuCalculado` sin
  `esAuxiliar`; `FilaSnapshot` sin `cdAuxiliar`; `ParametrosCalculo` sin
  `porcentajeIndirectoApu` (no-links N04 §2 confirmado por Plan 014).
  `ApuSnapshot.porcentajeIndirecto` y `porcentajeHerramientaMenor`
  (nullables) son los únicos overrides por APU; `ParametrosCalculo` lleva los defaults del
  proyecto y su `ReglaRedondeo`.
- **`Fixture.java`:** no tocar las assertions de los GMs; solo reparaciones
  justificadas (con STOP conditions documentadas).

**Para cambios futuros al motor:** abrir `plans/0NN-motor-fix.md`
siguiendo el patrón de `plans/006`. Cada cambio debe:
1. Justificar el cambio por un cambio de requerimientos funcionales.
2. Actualizar `CLAUDE.md` y `thesis-docs/CLAUDE.md` con la nota
   correspondiente.
3. NO tocar tolerances de GMs existentes.
4. Re-correr `./gradlew test` completo y reportar baseline + delta.

## Verification commands (memorize)

```bash
./gradlew build -x test            # both apps, no tests
./gradlew test                     # both suites
./gradlew :core:test --tests 'ec.uce.propuestas.motor.*'   # motor only
./gradlew :core:test --tests 'ec.uce.propuestas.usuario.*' # auth only
./gradlew :documentos:test                                # independent service
./gradlew --console=plain :core:quarkusDev                 # Core live reload
./gradlew --console=plain :documentos:quarkusDev           # Documentos
```

Do **not** hardcode a post-change total. After any run, report the real
counts from the XML results instead of predicting them:

```bash
grep -ho 'tests="[0-9]*"\|failures="[0-9]*"\|errors="[0-9]*"\|skipped="[0-9]*"' \
  core/build/test-results/test/TEST-*.xml documentos/build/test-results/test/TEST-*.xml
```

## Repo conventions

- **Package structure**: vertical slices per module (`usuario/`, `motor/`,
  `common/`, `insumo/`, `apu/`, `presupuesto/`, `cronograma/`, `documento/`, ...)
  under `core/src/main/java/ec/uce/propuestas/`. See `08-codebase-design.md §1`.
- **Deep modules only get `Service` + `Repository`**: motor, recalculo,
  versionado, documento, importacion, invitacion-tokens, correo. Plain
  CRUD is `Resource → Panache` direct. Don't invent `UsuarioService` for
  profile CRUD.
- **DTOs are Java `record`s**, camelCase JSON, `@Valid` at the resource
  boundary. Bean validation for format; business rules in the service.
- **REST base path**: `/api/v1` via `@ApplicationPath` on
  `common/RestApplication.java`. Never hardcode `/api/v1` in per-resource
  `@Path`.
- **Compresión**: el JSON sale comprimido (`quarkus.http.*compress*`, fijo al compilar). Un método que
  devuelva un token, un ticket o una clave lleva `@Uncompressed` ([`plans/056`](plans/056-compresion-y-borrado-restaurado.md)).
- **Role checks**: `@RolesAllowed({"USUARIO","SUPER_ADMIN"})` on the
  resource class or method. `@PermitAll` explicitly on public endpoints.
- **Panache entities**: `PanacheEntityBase` + explicit `@Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)` to map to Postgres
  `BIGINT GENERATED ALWAYS AS IDENTITY`. **Do not use `PanacheEntity`** —
  its default sequence-based ID does not match the schema and startup
  fails under `hibernate-orm.schema-management.strategy: validate`.
- **Migrations**: `V{NNN}__{snake}.sql`. Never edit an applied migration;
  add a new one.
  `V001` es el esquema y `V002` los datos mínimos de arranque. Una migración nunca crea cuentas,
  proyectos, insumos ni plantillas: `MigracionesSinDatosIT` lo comprueba ([`plans/059`](plans/059-esquema-limpio-y-datos-aparte.md)).
- **Datos aparte** ([`docs/04`](docs/04-SEED-ESCENARIOS.md)): las cuentas de prueba, con `scripts/cuentas-de-prueba.sh`;
  las tres bases centrales y las plantillas de APU, con `scripts/cargar-catalogo.sh`; los ejemplos, después, con
  `scripts/cargar-ejemplos.sh`. En las pruebas,
  `support/CuentasDePrueba` y `support/ProyectosSembrados`; no copies ese SQL en una clase.
- **`semillas/catalogo/` y `semillas/ejemplos/` se generan** ([`plans/060`](plans/060-bases-centrales-y-ejemplos-enlazados.md)):
  se cambian los datos de `semillas/datos/` y se ejecuta `python3 scripts/genera_semillas.py generar`, nunca el SQL
  a mano (salvo `99-comprobar.sql`). `SemillasAlDiaTest` lo comprueba. El número `n` de un insumo ya publicado no se cambia ni
  se reutiliza: de él sale el identificador que lo enlaza con su base central. Los retirados van en `retirados.csv`.
- **`insumo.insumo_central_id`** dice de qué insumo central se copió uno de un proyecto. Se conserva al copiar un
  proyecto o una base, y las plantillas buscan primero por él, si el tipo y la unidad no cambiaron. Solo la
  copia de un ejemplo trae por él el precio vigente (`PreciosVigentesService`); ningún otro cambio del central
  llega. Se quita si el usuario lo convierte en otro insumo. Un disparador exige que apunte a una base CENTRAL.
- **Biblioteca de APU** ([`plans/062`](plans/062-biblioteca-de-apu.md)): las 694 plantillas del sistema salen de los APU de
  `semillas/datos/`. Cada línea lleva `insumoCentralId`, el `public_id` del insumo central. `ortografia.csv` corrige las
  bases centrales y la biblioteca, nunca los ejemplos. Si el proyecto ya tiene el insumo a otro precio, se mantiene el
  suyo y se avisa (`insumo-con-otro-precio`).
- **`insumo.updated_at`** es la fecha del precio: se conserva al copiar y solo cambia si cambia el precio. No le pongas
  `@PreUpdate`.
- **Proyectos de ejemplo**: Tulcán y dos de la UPEC. Los carga una vez `scripts/cargar-ejemplos.sh` en una cuenta
  SUPER_ADMIN; ni Flyway ni la imagen las llevan ([`plans/055`](plans/055-proyectos-de-ejemplo.md)). Guardan
  importes ya calculados: si cambia el motor, una tabla o la huella del presupuesto, `ProyectosUpecSeedIT` avisa y
  se regeneran.
- **Secrets**: Core development keys are local under `core/.secrets/jwt/`; test
  fixtures are under `core/src/test/resources/jwt/`. Ignored legacy keys in
  `src/main/resources/META-INF/resources/` are not part of either module and
  must not be moved or committed. Never commit production keys. `.env.example`
  documents the relevant environment variables.

## Working with plans

`plans/` conserva solo lo vivo; leer `plans/README.md` primero (qué sobrevive, estado por
ruta, pendientes, cómo añadir un plan).

1. Si un plan aplica, léelo completo. Los planes ejecutados se retiraron; su evidencia está
   en el código, las pruebas y el historial git.
2. **No edites código de una forma que los planes vigentes no autoricen**: sigue un plan
   existente o escribe uno nuevo (`plans/046-*.md`, numeración monótona).
3. Al terminar, actualiza `plans/README.md`; toca este archivo solo si cambia un invariante.

Los planes deben ser ejecutables por un modelo menos capaz: rutas, extractos de código,
comandos de verificación con salida esperada y salidas de escape («si X, STOP y reporta»).

## Traps this project has hit before (real war stories)

- **Datasource URL at global scope kills Dev Services in tests.** Put
  `quarkus.datasource.jdbc.url` under `%dev:` and `%prod:` only. Leaving
  it at global level, even as an env-var default, deactivates Dev
  Services for `%test`.
- **JWT key locations need a scheme**: `file:…` (dev, prod) or `classpath:…`
  (tests). A bare `privateKey.pem` fails with `MalformedURLException` at runtime.
- **`PanacheEntity` extends fails schema `validate`.** Always
  `PanacheEntityBase` + `@GeneratedValue(IDENTITY)`.
- **The IESS insumos CSV has no `codigo` column** and empty `unidad` on
  MO/EQ rows. `semillas/datos/01-cmt-2023/insumos.csv` uses synthetic codes and
  substitutes `'h'` per schema CHECK.
- **The EMELNORTE APU fixture has empty `secciones` and null `codigo`**
  — GM-24 is `@Disabled` for this reason. Not a code fix.
- **El libro redondea fila por fila** (2 decimales) y así lo hace la regla por defecto del motor (plan 046).
- **`quarkusDev` has no Dev Services** (`%dev` fixes `jdbc.url`, default
  `localhost:5432`) and runs inside the module: it reads `core/.env` and
  `core/.secrets/`, not the repo root ones. Without keys, login answers 500.
  Setup in `README.md`.
- **`gradlew` sometimes ships without the executable bit** — `chmod +x gradlew`
  if `./gradlew` says "permission denied" on WSL/macOS.
- **Gradle outputs to `build/`, not `target/`** — the fast-jars live at
  `{core,documentos}/build/quarkus-app/quarkus-run.jar`. The build context of both
  Dockerfiles is the repo root.

## What NOT to do

- Do not add framework code to `motor/`. Not even a `@Slf4j`.
- Do not add English translations of domain terms.
- Do not lower a golden-master tolerance from 0.00.
- Do not modify an applied Flyway migration; add a new one.
- Do not use `double` or `float` in any file that participates in cost
  arithmetic.
- Do not log tokens, passwords (raw or hashed), or PII (RNF-08).
- Do not add dependencies to any `build.gradle.kts` without a plan authorizing it.
- Do not run destructive git commands (`push --force`, `reset --hard`,
  `clean -fd`) without explicit user request.
- Do not silently work around fixture bugs in `thesis-docs`. Report them
  and stop.

## Contact points

- **Director:** Ing. Zoila de Lourdes Ruiz Chavez, PhD — final call on
  domain-semantic decisions.
