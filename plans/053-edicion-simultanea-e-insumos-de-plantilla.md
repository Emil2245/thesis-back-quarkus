# 053 — Ediciones que se perdían e insumos equivocados al usar una plantilla

- **Estado:** las dos partes corregidas (2026-12-23), en la rama local `fix/redondeo-oficial`.
- **Origen:** etapas 1 y 2 de `thesis-docs/plan/roadmap/04-ejemplos-y-velocidad.md`; medidas en
  `thesis-docs/plan/domain/_artifacts/ejemplos-y-velocidad-2026-12/` (informes B §5.1 y C §6).
- **Fuera de alcance:** velocidad, copiar proyectos, retirar V035 y V036, pantallas, motor y migraciones.

## Parte 1. Se perdía una edición simultánea

**Fallo.** Una persona cambia el reparto de una actividad mientras otra petición recalcula el mismo
presupuesto. Las dos reciben 200 y el reparto desaparece. `VersionSnapshotBuilder` leía las actividades y
solo después `CronogramaSincronizacionService` bloqueaba el presupuesto; tras la espera, Hibernate devolvía
las copias viejas y las reescribía.

**Regla: orden único de los bloqueos.**

1. La fila del proyecto, antes de leer lo que se va a cambiar.
2. Los presupuestos afectados, por `id` ascendente.
3. Sus actividades.

Editar el cronograma empieza en el paso 2, porque solo toca un presupuesto.

**Cambios.**

| Dónde | Qué |
|---|---|
| `RecalculoService.consolidarVersionYPropagar` | Bloquea el presupuesto antes de construir el snapshot |
| `RecalculoService` | Las versiones se recorren por `id`; el cambio de un insumo las tomaba sin orden |
| `ApuCrudService.actualizarPorcentajeIndirecto` y `guardarEspecificacionTecnica` | Bloquean el proyecto antes de leer el APU: pisaban la descripción que otra petición acababa de guardar |
| `VersionadoService.eliminar` | Bloquea proyecto y presupuesto; antes borraba sin bloquear y podía cruzarse con un recálculo |
| `VersionadoService.copiarVersion` y `marcarVigente` | Bloquean proyecto y presupuesto antes de leer. Si otra petición borra esa versión responden 404, no 500, y la copia no lee un cronograma a medio editar |
| `RecalculoPendiente` | Bloquea el proyecto antes de mirar si está pendiente. Retenía la fila pendiente y esperaba al proyecto, al revés que su borrado: «deadlock detected». Con varias réplicas, la segunda espera en vez de saltarse el proyecto |
| `ProyectoRepository.eliminarConContenido` | Bloquea los presupuestos antes de borrar actividades; podía cruzarse con quien edita el cronograma |

**¿Basta con bloquear ahí?** Sí. Las actividades y el cronograma solo se cargan en el módulo `cronograma`
(el snapshot ya no los lee desde el plan 054), y ninguna de sus rutas llama al recálculo: no pueden estar ya en
la sesión. Proyecto, APU, capítulos y rubros los protege el bloqueo del proyecto.

**Coste.** Quien edita el cronograma espera a que termine la consolidación en curso.

**Pruebas.** `EdicionSimultaneaCronogramaIT` retiene una fila y no lanza la segunda petición hasta que
PostgreSQL confirma que la primera espera (`support/ColaDeBloqueos`), así que el orden no depende del azar.
Antes de cada arreglo fallaban 10 de sus 12 casos.

## Parte 2. Se usaba otro insumo sin avisar

**Fallo.** La plantilla guardaba solo el código, y cada proyecto numera los suyos. Al aplicar en RE-CEP una
plantilla de LICO, `EQ-0001` dejaba de ser un martillo y pasaba a ser una retroexcavadora, sin aviso. Elegir a
mano un insumo de una base central tenía el mismo problema: se reutilizaba el del proyecto por el código, sin
mirar ni el tipo.

**Regla: qué es el mismo insumo.** Mismo tipo, descripción y unidad (`IdentidadInsumo`). No cuentan
mayúsculas, tildes ni espacios repetidos; la eñe sí. El precio no forma parte de la identidad.

**Al guardar una plantilla.** Cada línea lleva además `insumoDescripcion` e `insumoUnidad`, sin precio. Los
nombres son propios porque, en la plantilla de proyecto, `descripcion` ya es la de la cabecera y los capítulos.

**Al aplicarla.**

1. En el proyecto: el mismo insumo por código, por un código derivado de la misma raíz o, si hay exactamente
   uno, con cualquier código. Si hay varios no se elige: pueden tener precios distintos (Tulcán tiene 18 grupos
   repetidos).
2. En las bases centrales y luego en las personales: el mismo insumo por código y, si no, por un código
   derivado. Se copia al proyecto.
3. Si no hay ninguno, la fila queda pendiente: precio 0, con la descripción y la unidad de la plantilla.

Los insumos del proyecto se leen una vez por plantilla aplicada (`InsumosDelProyecto`). Los que se copian
mientras tanto se encuentran por su código, pero no por identidad: si el catálogo tiene el mismo insumo con dos
códigos y dos precios, la plantilla sigue usando los dos.

| `motivo` de la advertencia | Cuándo | ¿La fila tiene precio? |
|---|---|---|
| `no-existe-en-base-proyecto` | El insumo no está en ninguna base, o la plantilla no trae datos para comparar | No |
| `codigo-de-otro-insumo` | Además, ese código es de otro insumo del proyecto; el mensaje nombra los dos | No |
| `insumo-con-codigo-derivado` | El proyecto tiene ese código y tipo en otro insumo, y se usó el de la plantilla con un código derivado; el mensaje dice cuál, a qué precio y con qué código | Sí |

Un cuarto motivo, `insumo-con-otro-precio`, está en el [`062`](062-biblioteca-de-apu.md).

Hay un aviso por insumo, no uno por fila. El tercero sale cada vez que se aplica la plantilla, también cuando la
copia ya estaba: es lo que ocurre si el usuario renombró su insumo y el catálogo aún tiene el original.

**Código derivado.** Si el código ya es de otro insumo del proyecto, la copia se guarda como `EQ-0001 (2)`,
`EQ-0001 (3)`, etc. Si ya existe una copia del mismo insumo, se reutiliza. Los catálogos no terminan así, de
modo que no se confunden. Se recorta la raíz si pasaría de 50 caracteres.

**Elección manual.** El 409 `insumo-precio-distinto` (H-5.3) queda para el mismo insumo con otro precio. Si el
código es de otro insumo, incluida la misma descripción con otra unidad, se copia el elegido con su precio y un
código derivado, sin preguntar. `enProyecto`, en el selector, aparece solo si es el mismo insumo.

**Herramienta menor.** Un APU sin ella se guarda con `"sinHerramientaMenor": true` y se aplica sin ella. Está
junto a `secciones` en la plantilla de APU y dentro de `apu` en la de proyecto. Sin esa clave ni fila de
herramienta menor, se añade como antes.

**Plantillas ya guardadas.** Se resuelven por código y tipo, como antes. Las 12 de V012 no traen descripción;
5 de ellas tampoco declaran la herramienta menor. No hay migración.

**Límites.**

- Una fila pendiente que se vuelve a guardar en una plantilla conserva descripción y unidad, pero pierde el
  código original: `apu_detalle` no lo guarda.
- Un insumo renombrado en el proyecto ya no es el de la plantilla ni el del catálogo. Si el original aparece en
  otra base se usa ese, a su precio y con un código derivado: al aplicar una plantilla se avisa; al elegirlo a
  mano no, porque el usuario acaba de elegirlo.
- Si el proyecto tiene varios insumos iguales con otros códigos y no hay otro donde buscar, la fila queda
  pendiente y el aviso no menciona esos insumos.
- Copiar una base entera (`CopiaBaseService`) omitía los códigos existentes. Desde el
  [061](061-copiar-con-precios-vigentes-y-duplicar.md) solo omite el mismo insumo.

**Pruebas.** `InsumoDePlantillaIT`, `InsumoPrecioDistintoIT`, `IdentidadInsumoTest` y
`PlantillasEntreProyectosRealesIT`, que usa los proyectos reales precargados: el martillo de LICO en RE-CEP,
503AV3 de Tulcán (7,92), los 93 insumos comunes de IESS y Tulcán, y los 5 de los 26 insumos de LICO que RE-CEP
tiene con otro código. Con el código anterior fallaban 10 de los 17 casos que tenían las dos primeras; los
añadidos en la revisión también fallaban antes de su arreglo, salvo el que protege los precios de dos códigos
iguales del catálogo. En `InsumoPrecioDistintoIT` cambió el caso de la otra unidad: antes se rechazaba y ahora se
copia.

## Criterios de terminado

```bash
./gradlew :core:test --tests '*EdicionSimultanea*' --tests 'ec.uce.propuestas.recalculo.*'
./gradlew :core:test --tests 'ec.uce.propuestas.plantilla.*' --tests 'ec.uce.propuestas.insumo.*' \
  --tests 'ec.uce.propuestas.apu.*' --tests '*PlantillaLoteResourceIT' --tests '*PlantillasEntreProyectosRealesIT'
```

Sin fallos.
