# Plan 059: esquema limpio y datos aparte

- **Fecha:** 2026-12-28. **Estado:** hecho en la rama local `feat/datos-y-copias`.
- **Origen:** fase 2 del plan `roadmap/05-datos-del-sistema-y-copias.md` de `thesis-docs`. Kevin aprobó rehacer las
  migraciones: ninguna base desplegada guarda datos que haya que conservar.
- **Fuera de alcance:** el motor, sus valores esperados y las tolerancias; ampliar el catálogo (fase 3); quitar
  `plantilla_proyecto` (fase 5); los despliegues (fase 6).

## Contexto

Las 36 migraciones mezclaban el esquema con cuentas, insumos, plantillas y proyectos, y con correcciones de esos mismos
datos. Toda base nueva nacía con cuentas de clave pública y con un proyecto de prueba.

## Cambios

- **Migraciones.** `V001__esquema.sql` crea todo el esquema y `V002__referencia.sql`, los datos sin los que Core no
  funciona: 11 unidades (29 desde el 060), la fila de `parametros_sistema` y 4 valores de referencia. Las tablas se crean en el mismo orden
  que antes, porque PostgreSQL ejecuta las cascadas en el orden en que se crearon las claves
  ([`056`](056-compresion-y-borrado-restaurado.md)).
- **Regla.** Una migración nunca crea cuentas, proyectos, insumos ni plantillas. `MigracionesSinDatosIT` falla si alguna
  lo hace.
- **Sin `baseline-on-migrate`.** Con tablas y sin historial, Flyway daba V001 por aplicada y seguía. Ahora Core no arranca
  y lo dice.
- **Cuentas.** `scripts/cuentas-de-prueba.sh` crea al administrador, John y Ana con sus claves públicas. No toca una cuenta
  que ya existe, y falla sin crear nada si no queda un administrador útil. `SEED_ADMIN_PASSWORD` da otra clave al
  administrador, en el script o al arrancar Core. `SEED_JOHN_PASSWORD` y `SEED_ANA_PASSWORD` se retiran.
- **Producción.** Un SUPER_ADMIN con una contraseña de prueba no entra ni renueva la sesión: 403 `clave-publica`. John y Ana
  entran. `AuthService` prueba las dos contraseñas públicas contra el hash de la cuenta, después de validar la clave. Así
  da igual su correo y cómo llegó a tenerla: cambio de contraseña, recuperación, invitación o ascenso. No escribe nada; la
  primera versión desactivaba y reactivaba cuentas, y podía deshacer una baja.
- **Catálogo.** La base central de 93 insumos y las 12 plantillas de APU pasan a `semillas/`. El
  [`060`](060-bases-centrales-y-ejemplos-enlazados.md) cambia esa base por tres y le da su propio script.

Qué carga cada archivo: [`docs/04-SEED-ESCENARIOS.md`](../docs/04-SEED-ESCENARIOS.md).

## Bases que ya existían

Una base con el historial V001–V036 no arranca: las sumas no coinciden. Hay que crearla de nuevo, dejar que Core migre y
ejecutar los dos scripts. Lo que se quiera conservar se exporta antes. No use `flyway repair` ni edite el historial.

## Pruebas

Las pruebas que necesitan datos usan dos ayudantes: `support/CuentasDePrueba`, que ejecuta el mismo SQL que el script, y
`support/ProyectosSembrados`, que carga el catálogo y los proyectos de `semillas/`.

Retiradas, porque probaban migraciones que ya no existen:

| Prueba | Qué comprobaba | Dónde se comprueba ahora |
|---|---|---|
| `AvanceSeedMigrationTest` (V018) | Los avances numéricos pasan a texto | `ProyectosUpecSeedIT`: todos los avances de los ejemplos son texto |
| `CmtSeedWeightedAdvanceMigrationTest` (V019) | Corrige el avance de Tulcán sin pisar ediciones; se puede exportar | `ProyectosUpecSeedIT` y `TulcanRecalculoCompletoIT`: cronograma completo y exportable |
| `UceSeedWeightedAdvanceMigrationTest` (V020) | Lo mismo en un proyecto ya retirado, a medio programar | `CronogramaExportPreflightReglaTest`: a medio programar no se exporta |
| `NormalizeAdvanceMapsMigrationTest` (V021) | Convierte mapas de avance antiguos | Nada: no quedan mapas antiguos |
| `CentroMedicoTulcanScheduleIT` (V015, V031) | Meses inventados y su cambio por los publicados | `TulcanRecalculoCompletoIT`: los 6 meses publicados y sus importes |
| `RetiroProyectosSembradosTest` (V036) | Borra dos proyectos si nadie los tocó | `MigracionesSinDatosIT`: no se crea ninguno |
| `RepresentativeSeedsIT` (V002–V012) | Conteos sembrados, identificadores fijos y sin enlaces entre APU | `MigracionesSinDatosIT`, `CatalogoApuSeedIT`, `ProyectosUpecSeedIT` y `SchemaBaselineIT` |
| `V008SchemaIT` | `public_id` de capítulos y rubros | `SchemaBaselineIT` y `CronogramaSchemaIT` |

Reescritas:

- `SchemaBaselineIT` revisaba solo la V001 antigua; ahora, el esquema entero.
- `V009SchemaIT` pasa a `CronogramaSchemaIT`, sin las dos pruebas del paso de V008 a V009.
- `CentroMedicoTulcanSeedIT` y `TulcanRecalculoCompletoIT` revisan la semilla de Tulcán.
- `CuentasSembradasIT` prueba el script, el reemplazo al arrancar y las vías por las que un administrador podría acabar con
  una contraseña pública.

Bruno: `09-i02-i06` crea su base personal y su plantilla de proyecto, y `TC-06-11` pide un proyecto que sí existe. En
`11-cronograma` tres comprobaciones esperaban 4 decimales; son 8 desde el plan 047.

Con las carpetas 06 a 12 en una base limpia quedan cuatro casos que fallan:

- `TC-06-06`, `TC-09-01b` y `TC-10-17` no siguen la regla del indirecto: se cambia con `PUT /proyectos/{id}/ci`, y el
  individual hay que activarlo antes.
- `TC-12-P42-01` necesita Documentos y S3 en marcha.

## Para la fase 6 (despliegues)

- Dejar de pasar `SEED_JOHN_PASSWORD` y `SEED_ANA_PASSWORD`: Core ya no las lee.
- Definir `SEED_ADMIN_PASSWORD` en Core. Sin ella, el administrador recién creado recibe 403 `clave-publica`.
- Si se pasa también al script, el usuario de `psql` necesita permiso `CREATE` en la base, por `pgcrypto`. Con
  `log_statement=all`, PostgreSQL escribiría la contraseña en su registro.

## Criterios de terminado

- `pg_dump --schema-only` de una base con V001–V036 y de otra con V001 y V002: sin diferencias.
- Core arranca sobre una base vacía y sobre otra con cuentas y ejemplos, y las tres cuentas entran.
- Totales de los ejemplos: 395115.3155, 603591.86, 567376.32 y 3299999.905614.
- `./gradlew test` en verde.
