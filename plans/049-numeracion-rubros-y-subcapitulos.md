# 049 — Ítem repetido entre un subcapítulo y un rubro

- **Estado:** corregido (2026-12-22), en la rama local `fix/redondeo-oficial`.
- **Fallo:** un capítulo con subcapítulos y rubros directos daba el mismo ítem al primer subcapítulo y
  al primer rubro («1.1»). `capitulo.item` es único por presupuesto, pero `rubro.item` no tiene
  restricción y nada lo impedía.

## Regla

Los rubros directos continúan la numeración de los subcapítulos directos: con dos subcapítulos, el
primer rubro es «1.3». Un capítulo sin subcapítulos no cambia. Los rubros conservan su orden.

La calcula un solo sitio, `presupuesto/service/NumeracionRubros`:

| Ruta | Llamada |
|---|---|
| Crear, mover o borrar un capítulo (`CapituloService.renumerarArbol`) | `renumerarPresupuesto` |
| Crear o borrar un rubro (`RubroService`), APU manual completo y lote de plantillas | `renumerarYSiguiente` |
| Copiar una versión (`VersionadoService`) | `renumerarPresupuesto` sobre la copia |
| Crear un proyecto desde plantilla (`PlantillaProyectoService`) | `renumerarPresupuesto` |

No hay operación para mover o reordenar un rubro. Los capítulos siguen con sus dos pasadas por
`UNIQUE (presupuesto_id, item)`; los rubros se escriben después y no necesitan aparcarse.

## Quién ordena por el ítem

- **Cambiados:** la lista de actividades (`ActividadRepository.listarConRubroPorCronograma`) ordena por
  el ítem del rubro, y la hoja del cronograma exportado pone los subcapítulos antes que los rubros
  directos. Antes salía «1.3» delante de «1.1.1».
- **Ya estaban bien:** el presupuesto en Excel y PDF (subcapítulos y luego rubros), la hoja de APU, el
  MSPDI, el recálculo y la comparación de versiones, que solo mira capítulos raíz.
- **Huella del cronograma** (`PresupuestoFingerprint`): incluye el ítem del rubro. Al renumerar, un
  cronograma ya revisado pasa a «pendiente de revisar», igual que al mover un capítulo.
- **Sin cambiar:** `ValidacionPresupuestoService` ordena sus listas como texto («1.10» antes que «1.2»).
  Es anterior a este plan y solo afecta al orden de los avisos.

## Datos ya guardados

No hay migración. Un presupuesto con ítems repetidos se corrige:

- entero, al crear, mover o borrar cualquier capítulo;
- solo ese capítulo, al añadir o borrar un rubro en él.

Copiar la versión o crear un proyecto desde una plantilla da una copia ya corregida y no toca el
origen. Cambiar cantidades, precios, parámetros o descripciones no renumera.

## Criterios de terminado

- `./gradlew :core:test --tests '*NumeracionRubrosIT'` sin fallos: altas, 12 rubros con subcapítulos
  que se crean, mueven y borran, APU manual, lote, copia de versión, plantilla y cronograma.
