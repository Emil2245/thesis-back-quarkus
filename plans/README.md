# Planes de implementación — `thesis-back-quarkus`

Los planes de este directorio implementan decisiones ya tomadas en `thesis-docs`; no las
redefinen. Los planes ejecutados se retiraron: su evidencia vive en el código, las pruebas
(ITs, Bruno), `CLAUDE.md` y el historial git.

**Fuente de verdad (en `../../thesis-docs/plan/`):** `architecture/06-database-schema.md`
(DDL), `architecture/07-api-contract.md` (REST), `architecture/08-codebase-design.md`
(módulos), `domain/02-data-model.md` (fórmulas del motor), `roadmap/01-plan-iteraciones-xp.md`
(iteraciones).

## Qué sobrevive en `plans/`

| Archivo | Para qué se conserva |
|---|---|
| [`006-motor-consolidacion-fix.md`](006-motor-consolidacion-fix.md) | Plantilla de «plan de corrección del motor» (la cita `CLAUDE.md`). |
| [`014-motor-precision-no-links.md`](014-motor-precision-no-links.md) | Retiro de los enlaces entre APU y configuración de decimales. Su regla de redondeo la sustituyó el 046. |
| [`separar-en-microservicios/README.md`](separar-en-microservicios/README.md) | Decisiones y pendientes de la separación Core + Documentos. |
| [`045-limite-intentos-inicio-sesion.md`](045-limite-intentos-inicio-sesion.md) | **HECHO** (2026-12-19): 5 fallos en 15 min bloquean el correo 15 min (429 `demasiados-intentos`). |
| [`046-redondeo-oficial.md`](046-redondeo-oficial.md) | **HECHO en rama local** (2026-12-22): costos a 2 decimales, % de herramienta menor por APU, datos publicados de Tulcán y recálculo único. |
| [`047-cronograma-oficial.md`](047-cronograma-oficial.md) | **HECHO** (2026-12-22): pesos y avances con 8 decimales, cronograma publicado de Tulcán (6 meses) e importes por período en los documentos. |
| [`048-redondeo-configurable.md`](048-redondeo-configurable.md) | **HECHO en rama local** (2026-12-22): cada proyecto elige con cuántos decimales se calcula cada paso y qué hacer con los empates; seis perfiles con nombre. Comparado con diez documentos publicados. |
| [`049-numeracion-rubros-y-subcapitulos.md`](049-numeracion-rubros-y-subcapitulos.md) | **Fallo corregido en rama local** (2026-12-22): un subcapítulo y un rubro del mismo capítulo recibían el mismo ítem. |
| [`050-orden-lista-apus.md`](050-orden-lista-apus.md) | **Fallo corregido en rama local** (2026-12-22): la lista de APU paginaba sin orden; ahora sigue el del presupuesto. |
| [`051-reparto-de-partida.md`](051-reparto-de-partida.md) | **Fallo corregido en rama local** (2026-12-22): los montos por mes se movían en cada recálculo; ahora se escala siempre desde el reparto de partida (V034). |
| [`052-proyectos-upec-precargados.md`](052-proyectos-upec-precargados.md) | **HECHO en rama local** (2026-12-23): de dónde salen los datos de los dos proyectos de la UPEC. Cómo se cargan lo cambió el 055. |
| [`053-edicion-simultanea-e-insumos-de-plantilla.md`](053-edicion-simultanea-e-insumos-de-plantilla.md) | **Corregido en rama local** (2026-12-23). Uno: el recálculo pisaba el reparto del cronograma que otra petición guardaba a la vez; orden único de los bloqueos. Dos: una plantilla o una elección manual usaba otro insumo con el mismo código; ahora se comparan tipo, descripción y unidad. |
| [`054-velocidad-con-proyectos-grandes.md`](054-velocidad-con-proyectos-grandes.md) | **HECHO en rama local** (2026-12-23): con 818 APU, el desglose, las ediciones, el recálculo y la copia de versión pasan de hasta 29 s a menos de 0,6 s, con las mismas cifras. Reglas para no volver a consultar APU por APU. |
| [`055-proyectos-de-ejemplo.md`](055-proyectos-de-ejemplo.md) | **HECHO en rama local** (2026-12-23): proyectos de un administrador que cualquier usuario puede copiar; sus datos salen de Flyway a `semillas/`. Aplicar una plantilla de 818 APU baja de más de 17 s a unos 3 s y la lista de plantillas ya no envía su contenido. |
| [`056-compresion-y-borrado-restaurado.md`](056-compresion-y-borrado-restaurado.md) | **HECHO en rama local** (2026-12-23): en una base restaurada con `pg_dump` no se podía borrar una versión con rubros, porque las cascadas siguen el orden en que se crearon las claves. Además, el JSON de la API viaja comprimido, salvo tokens y descargas: con 818 APU, las vistas del cronograma pasan de 1 631 a 257 KB. |
| [`057-retiro-de-proyectos-sembrados.md`](057-retiro-de-proyectos-sembrados.md) | **HECHO en rama local** (2026-12-24): V036 quita los dos proyectos de prueba de V004 que no se podían usar, solo si nadie los tocó. Las colecciones de Bruno `08` y `09` crean su propio proyecto. |
| [`058-obtener-un-insumo.md`](058-obtener-un-insumo.md) | **HECHO en rama local** (2026-12-26): `GET /proyectos/{id}/insumos/{insumoId}`, para editar un insumo desde el APU que lo usa. |
| [`059-esquema-limpio-y-datos-aparte.md`](059-esquema-limpio-y-datos-aparte.md) | **HECHO en rama local** (2026-12-28): V001–V036 pasan a V001 (esquema) y V002 (datos de arranque). Cuentas, catálogo y proyectos se cargan con `scripts/`. Qué prueba sustituye a cada una de las retiradas. |
| [`060-bases-centrales-y-ejemplos-enlazados.md`](060-bases-centrales-y-ejemplos-enlazados.md) | **Primera parte HECHA en rama local** (2026-12-28): una base central por documento (621, 25 y 607 insumos), ejemplos enlazados con la suya y sin precios fijados, catálogo y ejemplos por separado, y los SQL generados desde `semillas/datos/`. La biblioteca de APU, en el 062. |
| [`061-copiar-con-precios-vigentes-y-duplicar.md`](061-copiar-con-precios-vigentes-y-duplicar.md) | **HECHO en rama local** (2026-12-28): la copia de un ejemplo toma los precios vigentes de la base central, un proyecto propio se puede duplicar y las dos admiten solo la estructura. Copiar una base ya no pierde insumos con el mismo código ni repite los que el proyecto tiene con otro, y la respuesta lo cuenta. |
| [`062-biblioteca-de-apu.md`](062-biblioteca-de-apu.md) | **HECHO en rama local** (2026-12-28): 694 plantillas del sistema sacadas de los tres documentos, con la escritura corregida; cada línea nombra su insumo central; aviso si el proyecto ya lo tiene a otro precio; búsqueda por el comienzo de cada palabra. |
| [`063-quitar-plantillas-de-proyecto.md`](063-quitar-plantillas-de-proyecto.md) | **HECHO en rama local** (2026-12-28): se quitan las plantillas de proyecto (9 rutas y su tabla); las sustituyen las copias de proyecto. Un administrador solo publica APU propios. `--solo-admin` en el script de cuentas. |
| [`064-estado-del-proyecto.md`](064-estado-del-proyecto.md) | **HECHO en rama local** (2026-12-29): el usuario cambia el estado de su proyecto con `PUT /proyectos/{id}`; la lista filtrada cuenta lo filtrado y una página negativa es un 400. |
| [`065-correcciones-de-la-auditoria-externa.md`](065-correcciones-de-la-auditoria-externa.md) | **HECHO en rama local** (2026-12-30): documentos sin identificadores ni apóstrofos y con toda la cantidad; una base de insumos por proyecto; el CSV recalcula una vez y admite punto y coma; más de 6 decimales o falta de unidad son un 400. |
| [`066-cambiar-codigo-y-tipo-de-un-insumo.md`](066-cambiar-codigo-y-tipo-de-un-insumo.md) | **HECHO en rama local** (2026-12-30): al editar un insumo se puede cambiar su código siempre y su tipo solo si ningún APU ni plantilla lo usa (409 `insumo-en-uso`). |
| [`067-modelo-de-licitacion-2026.md`](067-modelo-de-licitacion-2026.md) | **EN CURSO** (2027-01-01, rama `feat/modelo-sercop-2026`): modelo de licitación del SERCOP de 2026. Peso relativo en el presupuesto, total en letras y avisos al exportar importes con más de 2 decimales. |

## Estado por ruta (todo DONE salvo lo indicado en «Pendientes»)

| Planes | Ruta | Nota |
|---|---|---|
| 001–006, 014, 015 | Bootstrap, auth, motor, retiro del descuento por APU | GM-19/GM-20 cerrados sin residual por el 046; GM-24 omitido; la regla vive en `CLAUDE.md`. |
| 007–013 | Build Gradle, `proyecto`, `insumo`, `apu`, importación | Historial git. |
| 019–025 | Recálculo y módulo `presupuesto` (I-07) | |
| 026–031 | Cronograma y su exportación (I-08…I-10) | La exportación quedó en Documentos. |
| 032–040 | Panel Super-Admin y log D-13 (I-11) | Técnicamente DONE; piloto SUS pendiente (`docs/tesis/piloto-sus/04-estado.md`). |
| 041–044 | Usos de insumo, orden natural de `item` y bases personales | |
| búsquedas de plantilla 001–005 | FTS paginada, seed de plantillas, aplicación en lote, APU manual | Contrato en `07-api-contract.md`. |
| `separar-en-microservicios` 01–05 | Core + Documentos, POST + ticket | Desplegado y probado en k3d (E0–E7) y en OpenShift Developer Sandbox (2026-12-19); los GET de bytes están retirados. |

## Pendientes

- I-12 aún no está planificada.
- Piloto SUS 1–2 sin ejecutar (sin participantes): `docs/tesis/piloto-sus/`.
- Pendientes de la separación en microservicios: ver `separar-en-microservicios/README.md`.

## Cómo añadir un plan

- El siguiente número libre es **068**; la numeración es monótona y no se reutiliza.
- Nombre `NNN-slug.md`. Empieza con «Contexto» (el porqué), lista explícitamente los
  archivos dentro y fuera de alcance y termina con «Criterios de terminado»: comandos con
  salida esperada, no prosa.
- Incluye salidas de escape: si hay una ambigüedad no cubierta por el plan ni por
  `thesis-docs`, detenerse y reportar. Las reglas de dominio están congeladas por
  entrevistas con los interesados.
- Usa el vocabulario de dominio en español de `thesis-docs/plan/domain/03-glosario.md`.
- Al terminar, actualiza la tabla de arriba (o elimina el plan si ya no aporta) y `CLAUDE.md`
  solo si cambia un invariante.
