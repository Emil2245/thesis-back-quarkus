# 052 — Dos proyectos de la UPEC precargados

- **Estado:** hecho (2026-12-23), en la rama local `fix/redondeo-oficial`.
- **Contexto:** los dos casos adjudicados de la UPEC solo existían en una base local, cargados por la API.
  Una instalación nueva debe traerlos, igual que trae «Cetro Médico Tulcán». Origen de los datos:
  `thesis-docs/plan/roadmap/03-casos-ganadores-upec.md`.

| Migración | Proyecto | Contenido | Total |
|---|---|---|---|
| V035 | `LICO-UPEC-2026-004` | 2 versiones (referencia y oferta adjudicada) de 11 APU; 26 insumos; 4 meses | 603591.86 y 567376.32 |
| V036 | `RE-CEP-UPEC-2025-014` | 1 versión de 818 APU; 130 capítulos, 5672 filas, 611 insumos; 12 meses | 3299999.905614 |

## Decisiones

- **Se copian los datos ya calculados por el sistema**, con todos sus decimales. No hay recálculo al
  arrancar: las migraciones no añaden nada a `recalculo_pendiente`.
- **Dueño** `john@uce.edu.ec` y **estado `FINALIZADO`**, como Tulcán. En el código ese estado solo impide
  borrar el proyecto; abrir, editar, copiar versiones y exportar no lo miran. No hay forma de cambiarlo
  desde la aplicación, así que los ejemplos no se pueden borrar.
- **Bases ya instaladas:** Flyway aplica V035 y V036 también allí. No hacen nada si john no existe o si
  ya tiene un proyecto con ese código.
- **Identificadores:** los ids internos los asigna la base. Los `public_id` son fijos:
  `0192f6c4-7c8a-7abc-80VV-TTnnnnnnnnnn` (VV = migración, TT = tabla, n = fila).
- **Sin personas:** ninguno tiene firmantes y el generador se detiene si encuentra alguno.
- **La fila del martillo** del APU 1 del pequeño queda en 1.46, como la calcula el sistema; el original
  imprime 1.45. De ahí salen los 2.57 y 2.41 de diferencia con los totales publicados.
- **Cuatro fichas del grande** (293, 654, 655 y 656) llevan la fila «Materiales no impresos en el original
  (ficha N, monto deducido)».
- **Sin fecha de inicio:** los originales no la dan. Por eso el cronograma se exporta a Excel y PDF, pero el
  XML de Project pide completarla antes.

## Cómo se regeneran

Con la base de origen en marcha:

```bash
Q="docker exec -i redondeo-pg psql -U propuestas -d propuestas"; M=core/src/main/resources/db/migration
python3 scripts/genera_semilla_proyecto.py LICO-UPEC-2026-004 35 --psql "$Q" > $M/V035__proyecto_upec_cubiertas.sql
python3 scripts/genera_semilla_proyecto.py RE-CEP-UPEC-2025-014 36 --psql "$Q" > $M/V036__proyecto_upec_estancia_academica.sql
```

El guion solo lee y repite byte a byte la misma salida. Guarda en una fila cada APU con su rubro y su
actividad, y omite lo que es igual al insumo; si un proyecto no cumple esos supuestos, se detiene. Una vez
desplegadas, V035 y V036 no se tocan: un cambio va en una migración nueva.

## Medidas (laptop, 2026-12-23)

| | V035 | V036 |
|---|---|---|
| Tamaño | 20 KB | 522 KB |
| Tiempo en una base vacía, según Flyway | 38 ms | 554 ms |

Las 36 migraciones suman 2.9 s. El listado de proyectos de john tarda 10 ms.

## Criterios de terminado

- `./gradlew :core:test --tests '*ProyectosUpecSeedIT'` sin fallos: conteos, totales, regla de redondeo,
  rubros enlazados al cronograma y recálculo que no cambia ninguna cifra guardada.
- Comparación de las 11 621 filas sembradas con la base de origen, sin diferencias (hecha a mano).

## Pruebas ajustadas

`CentroMedicoTulcanSeedIT` contaba los proyectos con indirectos propios que V017 habilitó. V035 siembra
después otro proyecto así, y la consulta lo excluye por su código. Los valores esperados no cambian.

`ApuDocumentoEvidenceIT` y `PresupuestoDocumentoEvidenceIT` esperan ahora 17 consultas en vez de 16. No es por
esta semilla: desde V033 el cronograma de Tulcán está revisado y la captura calcula también la huella del
presupuesto, una sola consulta más; antes se detenía al no encontrar revisión.
