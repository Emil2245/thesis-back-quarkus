# 052 — Dos proyectos de la UPEC precargados

- **Estado:** hecho (2026-12-23), en la rama local `fix/redondeo-oficial`. **La forma de cargarlos cambió con el
  plan [055](055-proyectos-de-ejemplo.md):** V035 y V036, que nunca se desplegaron, se retiraron de Flyway y son hoy
  las semillas 02 y 03, a nombre de un administrador. Sigue vigente lo que dice este plan sobre los datos.
- **Contexto:** los dos casos adjudicados de la UPEC solo existían en una base local, cargados por la API.
  Una instalación nueva debe traerlos, igual que trae «Cetro Médico Tulcán». Origen de los datos:
  `thesis-docs/plan/roadmap/03-casos-ganadores-upec.md`.

| Semilla | Proyecto | Contenido | Total |
|---|---|---|---|
| 02 | `LICO-UPEC-2026-004` | 2 versiones (referencia y oferta adjudicada) de 11 APU; 26 insumos; 4 meses | 603591.86 y 567376.32 |
| 03 | `RE-CEP-UPEC-2025-014` | 1 versión de 818 APU; 130 capítulos, 5672 filas, 611 insumos; 12 meses | 3299999.905614 |

## Decisiones

- **Se copian los datos ya calculados por el sistema**, con todos sus decimales. No hay recálculo al cargar.
- **Estado `FINALIZADO`**, como Tulcán. En el código ese estado solo impide
  borrar el proyecto; abrir, editar, copiar versiones y exportar no lo miran. No hay forma de cambiarlo
  desde la aplicación, así que los originales no se pueden borrar.
- **Identificadores:** los ids internos los asigna la base. Los `public_id` son fijos:
  `0192f6c4-7c8a-7abc-80SS-TTnnnnnnnnnn` (SS = semilla, TT = tabla, n = fila).
- **Sin personas:** ninguno tiene firmantes y el generador se detiene si encuentra alguno.
- **La fila del martillo** del APU 1 del pequeño queda en 1.46, como la calcula el sistema; el original
  imprime 1.45. De ahí salen los 2.57 y 2.41 de diferencia con los totales publicados.
- **Cuatro fichas del grande** (293, 654, 655 y 656) llevan la fila «Materiales no impresos en el original
  (ficha N, monto deducido)».
- **Sin fecha de inicio:** los originales no la dan. Por eso el cronograma se exporta a Excel y PDF, pero el
  XML de Project pide completarla antes.

## Criterios de terminado

- `./gradlew :core:test --tests '*ProyectosUpecSeedIT'` sin fallos: conteos, totales, regla de redondeo,
  rubros enlazados al cronograma y recálculo que no cambia ninguna cifra guardada.
- Comparación de las 11 621 filas sembradas con la base de origen, sin diferencias (hecha a mano).

## Pruebas ajustadas

`ApuDocumentoEvidenceIT` y `PresupuestoDocumentoEvidenceIT` esperan ahora 17 consultas en vez de 16. No es por
estos proyectos: desde V033 el cronograma de Tulcán está revisado y la captura calcula también la huella del
presupuesto, una sola consulta más; antes se detenía al no encontrar revisión.
