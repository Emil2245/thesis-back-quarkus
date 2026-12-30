# Plan 065: correcciones de la auditoría externa (documentos, insumos y APU)

- **Fecha:** 2026-12-30. **Estado:** hecho en la rama local `feat/datos-y-copias`.
- **Origen:** fallos comprobados del informe de la auditoría externa. Los códigos H-NN son los del informe.
- **Fuera de alcance:** el motor, las tolerancias y los valores esperados de los golden masters.

## Documentos

- El cronograma (PDF y Excel) imprime la cantidad con todos sus decimales, como el presupuesto (H-01).
- Los textos salen tal cual en los tres Excel y en el PDF: un nombre que empieza por `=` se guarda como texto, sin
  apóstrofo delante (H-06).
- `HojaExcel` da un nombre de hoja válido a los tres Excel: caracteres reservados, comillas simples en los extremos,
  31 caracteres e «History» (H-07).
- Especificaciones en Word: hoja A4, un párrafo por línea y sin los caracteres que XML no admite (H-08).
- APU y presupuesto ya no imprimen identificadores internos, y los subtotales del pie llevan el nombre de su sección
  (H-09).

## Insumos y APU

- **Una base por proyecto (H-11).** Nace con el proyecto y con la copia. `ux_base_insumos_proyecto` impide una segunda, y
  `asegurarBaseProyecto` usa `ON CONFLICT DO NOTHING`: dos peticiones a la vez acaban con la misma.
- **Importar un CSV recalcula una vez, al final (H-21).** Con treinta filas en una obra de 818 APU: de 1056 consultas a
  244. Las filas malas se informan y las buenas se guardan. Si el recálculo falla no se guarda ninguna, y el mensaje
  nombra las filas que cambiaron un insumo.
- **El CSV admite punto y coma (H-21)**, según la cabecera, y solo entonces la coma decimal (`12,50`). Un precio que
  podría llevar miles (`1.234`, `1.234,50`) es un error de su fila. La marca inicial de Excel no estorba.
- **Editar la descripción o la unidad de un insumo**, a mano o por CSV, las cambia en sus filas de APU de todas las
  versiones, y ningún importe (H-19).

## Contrato

- Cantidad y rendimiento con más de 6 decimales: 400 `validacion`, «cantidad admite hasta 6 decimales» (H-02). Los ceros
  a la derecha no cuentan. Vale para las filas de APU, el APU manual completo y los rubros.
- Material o transporte sin `unidad`, al crear y al editar: 400 `validacion`, «Unidad requerida» (H-26). En mano de obra
  y equipo sigue siendo `h` y no hace falta enviarla.

## Criterios de terminado

`./gradlew :documentos:test` y, en Core, los paquetes `insumo`, `apu`, `presupuesto`, `proyecto`, `plantilla` y
`recalculo` → BUILD SUCCESSFUL. Pruebas nuevas: `TextoComoFormulaTest`, `BaseDelProyectoIT` y
`TextoDelInsumoEnLosApuIT`.
