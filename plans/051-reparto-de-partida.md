# 051 — Los montos por mes se movían al recalcular

- **Estado:** corregido (2026-12-22), en la rama local `fix/redondeo-oficial`.
- **Fallo:** pasar los indirectos de 20 % a 21 % y volver a 20 % dejaba algún mes con unos centavos
  distintos, y la diferencia crecía con cada vuelta. En un proyecto de 818 APU se midió 0.05 en una
  vuelta, 0.16 en tres y 0.61 tras muchas.

## Causa

Cuando cambia el peso de una actividad, su avance se escala al peso nuevo y el resto del redondeo va a
los últimos períodos. Se escalaba el resultado del recálculo anterior, que ya llevaba su propio resto.
Los restos se sumaban siempre en los mismos meses.

## Regla

- Cada actividad conserva su **reparto de partida**: el avance y el peso que tenía la última vez que
  alguien lo fijó. Todo recálculo escala desde ahí, nunca desde el recálculo anterior. El avance depende
  solo del reparto de partida y del peso actual, así que los mismos parámetros dan los mismos meses.
- V034 añade `avance_partida` y `peso_partida`. Vacías significan que el avance actual es el de partida;
  se llenan en el primer cambio de peso. Por eso V034 no rellena datos.
- Editar el avance fija una partida nueva. Guardar el mismo avance no cambia nada.
- Con peso 0 el avance es todo ceros. La partida se conserva y el reparto vuelve al recuperar el peso;
  mover o redimensionar en ese estado actúa sobre la partida.
- Copiar una versión copia también la partida. Las plantillas de proyecto no guardan cronograma.
- `RepartoAvance` es el único sitio que cambia el avance de una actividad ya creada.

La huella del presupuesto no incluye avances, así que la revisión del cronograma no cambia. El
recálculo escribe bajo el mismo bloqueo del presupuesto que antes.

## Límites

- Lo que se movió antes de V034 no se deshace: el avance actual de esos datos pasa a ser la partida.
- Si se edita el avance mientras los parámetros son otros, la partida es la de esa edición. A partir de
  ahí, ir y volver también es exacto.

## Pruebas antiguas

`CmtSeedWeightedAdvanceMigrationTest` y `UceSeedWeightedAdvanceMigrationTest` usan los servicios actuales
sobre V018–V020. Añaden las dos columnas vacías; sus valores esperados no cambiaron.

## Criterios de terminado

`./gradlew :core:test --tests '*CronogramaIdaYVueltaIT' --tests '*TulcanRecalculoCompletoIT'` sin fallos:
ida y vuelta repetida por indirectos, regla de redondeo, insumo y cantidad; edición entre recálculos con
reparto parcial; peso que pasa por 0; copia de versión; y Tulcán con sus seis meses publicados después
de cambiar los indirectos y volver.
