# 067 — Modelo de licitación de obras del SERCOP de 2026

**Estado:** hecho el 2027-01-01 en la rama `feat/modelo-sercop-2026` (backend, frontend y despliegue); sin unir ni desplegar

## Contexto

La resolución R.E-SERCOP-2026-0008 (15-12-2026) trae un modelo nuevo de licitación de obras. Pide los valores en
dólares, sin IVA y con dos decimales; el precio total en números y en letras (p. 62 del PDF); y una tabla 1.5 con la
columna «Peso relativo» (p. 72). El cuadro del APU es recomendado (p. 73). Los procesos anteriores terminan con su
modelo, así que la regla de redondeo sigue siendo de cada proyecto.

## Decisiones

1. **Peso relativo** = precio total del rubro ÷ total del presupuesto × 100. La resolución no da la fórmula: es un
   **supuesto**. Lo calcula Core con `PesoPonderadoCalculador`, en el mismo orden que el cronograma (item y después
   id), aunque no haya cronograma. Documentos solo lo imprime, con `display.precisionPorcentaje` decimales.
2. El contrato sigue en `VERSION = 1`: el campo es opcional, como `redondeo` en el plan 048. Un Core anterior no lo
   envía y la columna sale vacía; un Documentos anterior lo ignora.
3. La fila TOTAL lleva la suma de los pesos recibidos: 100, o 0 si el total es cero.
4. **Total en letras**, función pura en `documentos`, sin dependencias. La línea de la oferta usa siempre 2 decimales
   en números y en letras, y las dos salen del mismo valor redondeado; la fila TOTAL sigue con la precisión de
   pantalla. Según el art. 101 del Reglamento, si difieren valen las letras.
5. Textos: una sola forma para todos los importes, `UNO CON 00/100 DÓLARES DE LOS ESTADOS UNIDOS DE AMÉRICA`, también
   en los millones exactos (`UN MILLÓN CON 00/100 DÓLARES…`). La resolución no fija cómo escribir los centavos; se
   sigue el modelo de contrato, que pone la moneda después de toda la cantidad (p. 93 del PDF). Con otra moneda se
   escribe su código en lugar de «dólares».
6. **Avisos al exportar**, sin bloquear: `decimales-por-regla` (un importe calculado que se imprime tiene más de 2
   decimales) y `decimales-por-insumos` (una tarifa o un precio de insumo impreso los tiene). Cantidades,
   rendimientos y porcentajes no cuentan. Ningún precio se recorta. Los ceros de relleno tampoco: con un paso a 3
   decimales, 10.120 no avisa, aunque la pantalla de parámetros diga que esa regla no cumple.

## Alcance

Dentro: `documentos-contract`, `documento/exportacion` de Core, los dos generadores del presupuesto, sus pruebas y los
JSON de prueba. Fuera: `motor/`, golden masters, tolerancias, regla por defecto, `semillas/`, migraciones, cronograma,
separar indirectos y utilidad, y agregado ecuatoriano.

## Criterios de terminado

- `./gradlew test`: 0 fallos en los módulos, sin cambios en `motor/` ni en `semillas/` (`git diff --stat origin/main`).
- Los precios y totales de los tres ejemplos, en Excel y PDF, son iguales a los de `origin/main`.
- La columna y la línea en letras se leen enteras en A4 vertical y horizontal, también con 818 rubros.

## Resultado (2027-01-01)

- Core 1 582 pruebas y Documentos 259: 0 fallos; 1 y 2 omitidas, las de siempre.
- Quince documentos de los tres ejemplos, comparados con los de la versión anterior: en los de APU no cambia ninguna
  celda ni número; en los de presupuesto solo se añaden la columna y las letras.
- Los 1 127 pesos de los tres ejemplos son iguales a los de su cronograma y suman 100.
- Letras comprobadas contra un generador independiente en 1 713 993 importes, sin diferencias.
