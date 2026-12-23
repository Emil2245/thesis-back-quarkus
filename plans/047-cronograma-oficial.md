# 047 — Cronograma valorado según el documento publicado

- **Estado:** hecho (2026-12-22), en la rama `fix/redondeo-oficial`.
- **Completa** el plan 046, que dejó el cronograma fuera de alcance.

## Contexto

Dos fallos impedían que el cronograma de Tulcán coincidiera con lo publicado en
COTO-CSB-TU-2025-001:

1. **Poca exactitud.** El peso y el avance se guardaban en puntos del proyecto con 4 decimales. En
   un presupuesto de 395 115.32, una unidad de la última cifra son 0.40 dólares: la inversión de un
   mes se desviaba hasta 13.91 y 208 de los 298 rubros, un centavo o más.
2. **Datos inventados.** V015 había repartido los rubros en 12 meses por orden de lista. El
   documento firmado tiene 6 meses y 18 actividades con su porcentaje por mes.

## Decisiones

| Tema | Decisión |
|---|---|
| Escala | Pesos y avances con **8 decimales** (`EscalaAvance.DECIMALES`, `NUMERIC(11,8)`). El concepto no cambia: siguen siendo puntos del proyecto y suman 100 |
| Inversión de cada período | El acumulado se redondea a 2 decimales y el parcial es la diferencia con el acumulado anterior: los meses impresos suman el total impreso |
| Datos de Tulcán | V031: porcentajes por mes del documento firmado, aplicados a los rubros que agrupa cada actividad. Plazo de 12 a 6 meses. No toca un cronograma que alguien haya reprogramado |
| PDF y Excel | Cada período lleva el importe del rubro; el PDF añade debajo la parte del rubro. El pie usa los renglones y el orden del formulario 1.8, con los porcentajes a 2 decimales |
| XML de Project | Sigue con 4 decimales: sus campos de texto admiten 255 caracteres |

Se descartó guardar el porcentaje de cada rubro en lugar de puntos del proyecto: daba la misma
exactitud y obligaba a cambiar la API, la validación y la pantalla.

## Diferencia con el documento firmado

El cronograma firmado suma 389 912.95 y el presupuesto publicado, 395 115.32. Coinciden 16 de las
18 actividades; difieren Pisos (−1 813.14) y Gases medicinales (−3 389.22). El sistema toma los
importes del presupuesto, así que cierra en 395 115.32:

| Mes | 1 | 2 | 3 | 4 | 5 | 6 |
|---|---|---|---|---|---|---|
| Inversión | 17 093.01 | 25 197.08 | 7 862.82 | 45 066.95 | 71 818.76 | 228 076.70 |
| Acumulado | 17 093.01 | 42 290.09 | 50 152.91 | 95 219.86 | 167 038.62 | 395 115.32 |

## Despliegue

El frontend debe desplegarse antes que el backend o a la vez: el anterior trunca los avances a 4
decimales al guardar. V031 depende del recálculo único de V030, que lleva los pesos a la escala
nueva en todos los proyectos con composición.

## Aviso «cronograma desactualizado» en Tulcán (corregido, 2026-12-22)

El proyecto recién sembrado se exportaba con ese aviso. No lo causaban V030 ni V031: el aviso sale si
el total o la huella del presupuesto no son los de la última revisión, y la semilla nunca tuvo esos
datos completos. V004 lo sembró revisado, pero con el total impreso (395115.32, no 395115.3155) y sin
huella, porque esa columna llegó en V009.

V033 guarda el total y la huella del presupuesto publicado. Son constantes, así que si alguien cambió
ese presupuesto no coinciden y el aviso sigue saliendo. No toca una revisión hecha desde la aplicación.
Es una migración nueva para no cambiar V031 en las bases locales que ya la aplicaron.

## Criterios de terminado

- `TulcanRecalculoCompletoIT`: la versión sembrada y una copia dan la tabla anterior.
- `CentroMedicoTulcanScheduleIT`: V031 respeta un cronograma reprogramado.
- `./gradlew test` sin fallos.
