# 050 — La lista de APU no tenía orden

- **Estado:** corregido (2026-12-22), en la rama local `fix/redondeo-oficial`.
- **Fallo:** `ApuRepository.listarDePresupuesto` paginaba sin `ORDER BY`. La lista salía en el orden
  físico de la tabla («8, 1, 2, 3…»), cambiaba al editar un APU y, con varias páginas, podía repetir u
  omitir alguno.

## Regla

La lista sigue el orden del presupuesto: el ítem del rubro, comparado número a número («1.2» antes que
«1.10»). Los APU sin rubro van al final. Los empates se resuelven por `id`. Es igual con búsqueda.

El orden lo da la base, porque ordenar después de paginar no sirve. `ItemJerarquico.ordenSql` es el
equivalente en SQL de `ItemJerarquico.ORDEN`; una prueba compara los dos.

## Costo

La pantalla hacía además una consulta por APU para saber si tenía rubro. Ahora es una por página
(`idsVinculados`), así que el número de consultas no depende del tamaño.

## Otras listas paginadas

- Insumos de una base (`InsumoRepository.listarDeBaseConFiltros`): tampoco tenía orden. Ahora va por
  código, como el resto de listas de insumos.
- Catálogo de insumos (`listarDeBases`) y proyectos: tenían orden, pero no desempate. Se añadió `id`.
- Las demás (plantillas, bases, usuarios, valores de referencia y registro de actividad) ya eran
  estables.

## Criterios de terminado

- `./gradlew :core:test --tests '*ApuListaOrdenadaIT'` sin fallos: 27 APU con rubro en tres niveles y dos
  sin rubro, en páginas de 4, antes y después de editar, con y sin búsqueda.
