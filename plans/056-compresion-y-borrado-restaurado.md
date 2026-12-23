# 056 — Respuestas comprimidas y borrado en bases restauradas

- **Fecha:** 2026-12-23. **Estado:** hecho en la rama local `fix/redondeo-oficial`.
- **Origen:** etapas 9 y 10 de `thesis-docs/plan/roadmap/04-ejemplos-y-velocidad.md`.
- **Fuera de alcance:** el motor, sus valores esperados y las migraciones V001–V035. No hay migración nueva.

## 1. Borrar en una base restaurada (etapa 10)

**Fallo.** En una base restaurada con `pg_dump` no se podía borrar una versión con rubros: error 23001 en
`rubro_apu_id_fkey`. Se reprodujo en PostgreSQL 18 con las 35 migraciones, las tres semillas y su copia restaurada.

**Causa.** Al borrar un `presupuesto`, PostgreSQL ejecuta las cascadas en el orden en que se crearon sus claves
foráneas. Las migraciones crean la de `capitulo` antes que la de `apu`: los rubros se van con sus capítulos y los APU
quedan libres. `pg_dump` las recrea por nombre, y `apu_presupuesto_id_fkey` va antes que
`capitulo_presupuesto_id_fkey`: el APU se borra con el rubro todavía ahí y `RESTRICT` lo impide.

| Prueba: `DELETE FROM presupuesto` de 818 APU | Resultado |
|---|---|
| Base con migraciones | Borra |
| Base restaurada | Falla |
| Base con migraciones, recreando solo la clave de `capitulo` (pasa a ser la última) | Falla |
| Base restaurada, recreando solo la clave de `apu` (pasa a ser la última) | Borra |
| Base restaurada, con `NO ACTION` en `rubro.apu_id` | **Falla igual** |
| Base restaurada, con `NO ACTION DEFERRABLE INITIALLY DEFERRED` | Borra |

**Arreglo.** `VersionadoService.eliminar` borra primero los capítulos y después el presupuesto, como ya hacía
`ProyectoRepository.eliminarConContenido` con el proyecto. No depende del orden de las claves y sirve también para las
bases ya restauradas. Se descartó aplazar la clave: el aviso de un APU en uso llegaría al confirmar la transacción y no
en la sentencia.

**Las demás claves.** Solo hay tres `RESTRICT`:

| Clave | Situación |
|---|---|
| `rubro.apu_id` | Corregida aquí. La base sigue impidiendo borrar un APU en uso |
| `apu_detalle.insumo_id` | Borrar un proyecto con una sola sentencia SQL falla en cualquier base; la aplicación ya borra en orden |
| `proyecto.usuario_id` | Impide borrar un usuario con proyectos, que es lo que se quiere, en cualquier orden |

Borrar un rubro, un capítulo o un proyecto desde la aplicación funciona igual en las dos bases. Quien borre una versión
a mano con SQL debe borrar antes sus capítulos.

**Prueba.** `BorradoEnBaseRestauradaIT` recrea todas las claves en el orden de `pg_dump` (se comprobó que es el de una
restauración real) y borra versión, proyecto, rubro y capítulo. Una de sus pruebas exige que la cascada sola siga
fallando: si deja de hacerlo, el orden malo ya no se reproduce. Sin el arreglo falla el borrado de la versión.
