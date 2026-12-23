# 053 — Ediciones que se perdían e insumos equivocados al usar una plantilla

- **Estado:** parte 1 corregida (2026-12-23), en la rama local `fix/redondeo-oficial`.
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
| `ProyectoRepository.eliminarConContenido` | Bloquea los presupuestos antes de borrar actividades; podía cruzarse con quien edita el cronograma |

**¿Basta con bloquear ahí?** Sí. Las actividades y el cronograma solo se cargan en el módulo `cronograma` y en
el snapshot, y ninguna ruta de `cronograma` llama al recálculo: no pueden estar ya en la sesión. Proyecto,
APU, capítulos y rubros los protege el bloqueo del proyecto.

**Coste.** Quien edita el cronograma espera a que termine la consolidación en curso.

**Pruebas.** `EdicionSimultaneaCronogramaIT` retiene una fila y no lanza la segunda petición hasta que
PostgreSQL confirma que la primera espera (`support/ColaDeBloqueos`), así que el orden no depende del azar.
Antes del arreglo fallaban 8 de sus 10 casos.

## Criterios de terminado

```bash
./gradlew :core:test --tests '*EdicionSimultanea*' --tests 'ec.uce.propuestas.recalculo.*'
```

Sin fallos.
