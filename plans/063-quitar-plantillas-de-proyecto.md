# Plan 063: quitar las plantillas de proyecto

- **Fecha:** 2026-12-28. **Estado:** hecho en la rama local `feat/datos-y-copias`.
- **Origen:** fase 5 del plan `roadmap/05-datos-del-sistema-y-copias.md` de `thesis-docs`.
- **Fuera de alcance:** las plantillas de APU, el motor, sus valores esperados, las tolerancias y `semillas/`.

## Contexto

Una plantilla de proyecto guardaba la estructura de un proyecto para crear otro. Desde el
[plan 061](061-copiar-con-precios-vigentes-y-duplicar.md) eso lo hacen las copias, que además conservan precios,
parámetros y cronograma. Había dos caminos para lo mismo.

## Rutas que se quitan (`/api/v1`)

| Ruta | En su lugar |
|---|---|
| `GET /plantillas-proyecto` | `GET /proyectos-ejemplo` |
| `GET /plantillas-proyecto/{id}` | — |
| `DELETE /plantillas-proyecto/{id}` | — |
| `POST /proyectos/{proyectoId}/guardar-plantilla` | `POST /proyectos/{id}/copias` |
| `POST /proyectos/desde-plantilla/{plantillaId}` | `POST /proyectos-ejemplo/{id}/copias` o `POST /proyectos/{id}/copias` |
| `GET`, `POST /admin/plantillas-proyecto` y `PUT`, `DELETE /admin/plantillas-proyecto/{id}` | marcar un proyecto propio como disponible para copiar |

## Esquema

`V001` ya no crea la tabla `plantilla_proyecto` ni la columna `proyecto.plantilla_proyecto_origen_id`. Se edita la
migración porque no se ha publicado: una base que ya la aplicó tiene que crearse de nuevo.

`rubro.cantidad` sigue admitiendo 0. Es como nacen los rubros al copiar con `contenido: ESTRUCTURA`; la API sigue
pidiendo una cantidad mayor que 0 al crearlos o editarlos.

## De paso

- **Plantillas de APU del sistema.** `POST /admin/plantillas-apu` aceptaba el APU de cualquier usuario si se conocía su
  identificador. Ahora tiene que ser de un proyecto del propio administrador; si no, 404, exista o no. Antes, uno que no
  existía daba 400.
- **`scripts/cuentas-de-prueba.sh --solo-admin <psql…>`** crea solo al administrador ([`docs/04`](../docs/04-SEED-ESCENARIOS.md)).

## Pruebas

| Se comprobaba con una plantilla de proyecto | Ahora |
|---|---|
| Consultas que no crecen con los APU | `CopiaDeProyectoIT.copiar_no_hace_mas_consultas_con_mas_apu`: copiar y duplicar, `TODO` y `ESTRUCTURA` |
| 818 APU iguales al original | `CopiaDeProyectoIT.la_copia_es_igual_fila_a_fila…` |
| Numeración de rubros | `NumeracionRubrosIT.la_numeracion_antigua_se_corrige…` |
| Regla de redondeo | `ReglaRedondeoProyectoIT.copiar_la_estructura_lleva_la_regla…` |
| UUIDv7 en la ruta y dueño | `Plan07Uuidv7FronterasTest.TC_P07_COPIA_01` a `03` |
| Insumos con el mismo código y herramienta menor | `InsumoDePlantillaIT`, con plantillas de APU y con `ESTRUCTURA` |

## Criterios de terminado

- `./gradlew :core:spotlessCheck :core:test` sin fallos.
- `grep -rniE "plantilla_?proyecto|plantillas-proyecto" core api scripts semillas` sin resultados.
