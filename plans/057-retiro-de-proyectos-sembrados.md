# 057 — Retiro de los dos proyectos sembrados que no servían

- **Fecha:** 2026-12-24. **Estado:** hecho en la rama local `fix/redondeo-oficial`.
- **Origen:** prueba manual con la cuenta de Ana: su proyecto se abría con el aviso de que no hay versiones y no se
  podía editar.
- **Fuera de alcance:** el motor, sus valores esperados y las migraciones V001–V035.

## Fallo

V004 sembró tres proyectos para las primeras demostraciones. Dos ya no sirven:

| Proyecto | Problema |
|---|---|
| `UCE-CON-2026-A`, de Ana | No tiene ninguna versión del presupuesto, y «Nueva versión» siempre copia de otra: no hay forma de usarlo |
| `UCE-CON-2026-B`, de John | Presupuesto y cronograma a medias; el cronograma está desactualizado y no se puede exportar |

El tercero, «Cetro Médico Tulcán» (`CMT-2023`), se queda: lo usan las pruebas y las capturas. Un proyecto creado por la
aplicación no tiene el problema, porque nace siempre con su versión 1.

## Arreglo: V036

Borra los dos proyectos **solo si nadie los tocó**. Para saberlo compara lo que dejó V004:

- las filas con fecha (proyecto, versión, APU, insumos y cronograma) conservan la original;
- lo que no tiene fecha (firmantes, capítulos, rubros, avances y filas de los APU) conserva la misma huella `md5`.

Con cualquier diferencia el proyecto se queda. Hay una excepción: unos parámetros guardados en un proyecto sin ninguna
versión no cuentan, porque no calculan nada. Las copias que haya hecho un usuario no se tocan.

Se borra en el orden capítulos → versiones → proyecto por lo que explica el plan
[`056`](056-compresion-y-borrado-restaurado.md).

## Pruebas

- `RetiroProyectosSembradosTest`: intactos se borran; con un cambio en cantidades, capítulos, filas de APU, avances,
  firmantes, parámetros, datos del proyecto o una versión nueva, se quedan.
- `AvanceSeedMigrationTest` y `CentroMedicoTulcanSeedIT` revisan los proyectos retirados antes de V036;
  `RepresentativeSeedsIT` y `TulcanRecalculoCompletoIT` cuentan un solo proyecto sembrado.
- Bruno: `08-apu` y `09-i02-i06` crean su propio proyecto en vez de usar el sembrado, y los dos casos de recurso ajeno
  piden un proyecto que sí existe y es de otra persona. `08-apu` pasa 34 de 34 comprobaciones; en `06-proyecto` y
  `09-i02-i06` solo fallan `TC-06-06` y `TC-09-01b`, ya anotados en `api/bruno/README.md`.
