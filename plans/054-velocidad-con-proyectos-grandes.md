# 054 — Velocidad con proyectos de casi mil APU

- **Estado:** hecho (2026-12-23), en la rama local `fix/redondeo-oficial`.
- **Origen:** etapas 3, 4 y 5 de `thesis-docs/plan/roadmap/04-ejemplos-y-velocidad.md`; estudio en
  `thesis-docs/plan/domain/_artifacts/ejemplos-y-velocidad-2026-12/` (informe B).
- **Fuera de alcance:** motor, migraciones, índices, cachés, pantallas y plantillas de proyecto.

## Contexto

Con los 818 APU de `RE-CEP-UPEC-2025-014`, abrir el desglose tardaba 3,8 s; cambiar los indirectos, 11,8 s, y
copiar una versión, 29 s. PostgreSQL no era lento: cada operación le hacía miles de consultas pequeñas, una o
varias por APU. Además, Hibernate revisa todo lo cargado antes de cada consulta, para guardar lo pendiente, y
esa revisión crece con la sesión.

## Reglas para no volver a caer en ello

1. **Leer en bloque.** Nada de consultas dentro de un bucle de APU, filas o rubros. Se lee por versión y se
   reparte en memoria: `ApuCalculoService.calcularTodos` y `recalcularTodos`.
2. **Escribir solo lo que cambia.** Un importe que vale lo mismo se queda como está (`ImporteGuardado`): para
   Hibernate, `12.5` y `12.500000` son distintos y provocan una escritura.
3. **No desactivar la revisión de Hibernate.** Con menos consultas deja de pesar; sin ella salían totales viejos.
4. **Copiar con SQL.** `CopiaDeVersion` usa un `INSERT … SELECT` por tabla. Quien añada una columna a una tabla
   copiada decide ahí si se copia, se asigna o se omite; si no, `CopiaDeVersionIT` falla.
5. **Medir consultas, no segundos.** Las pruebas exigen el mismo número con 298 y con 818 APU. Cuentan con
   `ProyectosSembrados.consultas`: las estadísticas de Hibernate arrancan apagadas y sin encenderlas todo da 0.

El orden de los bloqueos del plan 053 no cambia. La copia bloquea el proyecto y la versión de origen hasta
terminar.

## Cambios

| Parte | Qué |
|---|---|
| Lecturas | El desglose y los documentos piden todos sus APU de una vez |
| Recálculo | Proyecto, insumo y APU usan el mismo camino: calcula en bloque y consolida cada versión una vez, por `id` |
| Consolidación | Lee los rubros con una consulta y ya no carga el cronograma dos veces. `CronogramaSincronizacionService` valida ahora los avances guardados |
| Escritura | Lotes de 50 sentencias (`statement-batch-size`) |
| Copia de versión | SQL en bloque, renumeración (plan 049) y recálculo completo de la copia |

## Medidas

RE-CEP, 818 APU y una versión. Core con 1,5 CPU y prioridad mínima, en la laptop en modo normal. Mediana en
segundos y número de consultas; las escrituras cuentan una a una aunque viajen en lotes.

| Operación | Antes | Después | Meta |
|---|---:|---:|---:|
| Desglose | 3,79 s · 6 341 | 0,11 s · 9 | 0,3 s y 12 |
| Cantidad de un rubro | 0,52 s · 1 774 | 0,23 s · 826 | 0,4 s |
| Fila de un APU | 0,50 s · 1 802 | 0,22 s · 840 | 0,4 s |
| Insumo usado en 142 APU | 3,94 s · 6 070 | 0,26 s · 1 486 | 0,4 s |
| Alta de un APU | 0,06 s · 42 | 0,03 s · 30 | 0,4 s |
| Alta de un rubro | 1,29 s · 983 | 0,14 s · 32 | 0,4 s |
| Borrado de un rubro | 1,29 s · 983 | 0,12 s · 33 | 0,4 s |
| Indirectos del proyecto | 11,8 s · 22 931 | 0,34 s · 2 596 | 1 s |
| Herramienta menor del proyecto | 25,4 s · 22 925 | 0,40 s · 3 893 | 1 s |
| Regla de redondeo | 9,16 s · 22 911 | 0,58 s · 6 914 | 1 s |
| Copiar una versión | 29,1 s · 37 808 | 0,47 s · 44 | 1 s |

Con tres versiones (2 454 APU): indirectos 1,5 s, herramienta menor 1,5 s y regla de redondeo 2,0 s, es decir,
menos de 1 s por versión. El Core no pasó de 620 MB con un montón de 384 MB.

## Las cifras no cambian

- Se repitieron 102 pasos en LICO, Tulcán y RE-CEP con el código anterior y el nuevo: cinco reglas de redondeo,
  porcentajes propios, ediciones, altas, borrados, cronograma y copias. Las tablas completas y las respuestas
  salieron iguales (2,1 millones de filas).
- 18 documentos (presupuesto, APU y cronograma en Excel y PDF): los Excel con el mismo contenido; los PDF, con
  el mismo texto y tamaño.

## Correcciones de la revisión

La revisión no encontró cifras cambiadas por este plan, pero sí dos fallos anteriores y dos pruebas que faltaban.

- **Insumo y APU con precios distintos.** Editar un insumo e importar un CSV leían insumos antes de bloquear el
  proyecto. Si otra persona cambiaba el precio mientras tanto, el APU se calculaba con el viejo. Ahora se bloquea
  y después se lee. También lo hacen borrar un insumo y duplicar un APU, que copiaba la cabecera anterior. Si el
  insumo o el proyecto ya no existen, la respuesta es 404.
- **CSV que decía «200» sin guardar.** Si el recálculo de una fila falla, la transacción queda anulada. La
  importación responde ahora 400, dice qué fila fue y no guarda ninguna.
- **Pruebas.** `RecalculoEnBloqueIT` compara además el costo hora, el costo y el subtotal de cada fila, también en
  la versión 2 de LICO. `CopiaDeVersionIT` copia un origen con importes viejos y exige los correctos.
- **Consolidación.** El total de un capítulo se busca por su `item`, sin recorrerlos todos.

## Límites

- Editar una cantidad cambia el peso de todas las actividades, así que escribe una fila por rubro.
- El tiempo crece con el número de versiones: un cambio del proyecto las recalcula todas.
- Aplicar plantillas quedó fuera; lo resuelve el plan [055](055-proyectos-de-ejemplo.md).
- La primera respuesta de una edición puede escribir `12.500000` donde antes decía `12.50`. El valor es el mismo
  y coincide con el de la lectura posterior.
- `apu.updated_at` ya no cambia si el recálculo deja el APU igual. La API no lo publica.

## Criterios de terminado

```bash
./gradlew :core:test --tests '*LecturasEnBloqueIT' --tests '*RecalculoEnBloqueIT' --tests '*CopiaDeVersionIT' \
  --tests '*EdicionSimultanea*' --tests '*ComparacionPublicadosTest' --tests '*ProyectosUpecSeedIT'
# BUILD SUCCESSFUL
```
