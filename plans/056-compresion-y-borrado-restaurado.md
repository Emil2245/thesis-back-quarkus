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

## 2. Comprimir las respuestas JSON (etapa 9)

`quarkus.http.enable-compression` en `application.yml`, solo para `application/json` y con nivel 1. En Quarkus 3.40.1.1
estas opciones quedan **fijas al compilar** (`VertxHttpBuildTimeConfig`): para cambiarlas hay que volver a construir la
imagen. Si el cliente no envía `Accept-Encoding`, recibe lo mismo de siempre.

**Lo que no se comprime.** Comprimir juntos un secreto y un texto que elige el atacante ayuda a adivinar el secreto
(BREACH). Llevan `@Uncompressed` todos los métodos de `/auth`, las exportaciones, que devuelven el ticket de descarga, y
la propia descarga. Los archivos quedan fuera también por su tipo. **Una ruta nueva que devuelva un token o una clave
debe llevar `@Uncompressed`.**

**Medidas** con el proyecto de 818 APU, en la laptop en ahorro de energía y con otros trabajos en marcha: valen las
proporciones. Mediana de la respuesta completa, sin red (15 repeticiones con 1,5 CPU y 9 con 0,4):

| Respuesta | Tamaño: antes → nivel 1 (nivel 6) | 1,5 CPU: antes → nivel 1 (nivel 6) | 0,4 CPU: antes → nivel 1 (nivel 6) |
|---|---|---|---|
| Vistas del cronograma | 1 631 → 257 KB (205) | 136 → 162 ms (260) | 231 → 224 ms (439) |
| Cronograma | 352 → 63 KB (50) | 50 → 61 ms (74) | 67 → 83 ms (132) |
| Presupuesto | 250 → 47 KB (38) | 39 → 45 ms (54) | 42 → 44 ms (73) |
| Lista de APU (100) | 25,6 → 5,3 KB (4,8) | 96 → 100 ms (96) | 89 → 97 ms (102) |

| CPU solo de comprimir | Nivel 1 | Nivel 4 | Nivel 6 |
|---|---|---|---|
| Vistas | 23 ms | 39 ms | 77 ms |
| Cronograma | 4 ms | 7 ms | 13 ms |
| Presupuesto | 4 ms | 6 ms | 11 ms |

- **Red de 10 Mb/s** (calculado con el tamaño): las vistas bajan de unos 1,5 s a unos 0,4 s y el presupuesto, de 0,25 a
  0,08 s.
- **Red local rápida:** no se gana y se pierden hasta unos 25 ms en la respuesta mayor. El equilibrio, por el coste de
  comprimir las vistas, está cerca de 500 Mb/s con una CPU libre y de 200 Mb/s con 0,4.
- **Nivel 1:** el 6 ahorra 52 KB más en las vistas, pero cuesta más del triple de CPU, y ese trabajo ocupa el hilo que
  atiende la red.
- Las respuestas pequeñas también se comprimen, porque Vert.x no tiene un mínimo. No se notó en el tiempo.

**Intermediarios.** Se probó a través de Traefik 3.7.5 y del nginx 1.30.9 de la reserva con Compose: la respuesta
llega comprimida y `/auth` no. Con HTTP/1.0 hacia Core no se comprime; es lo que usa por defecto nginx antes de 1.29.7.

**Prueba.** `CompresionRespuestasIT`: las vistas de 818 APU llegan comprimidas solo si el cliente lo admite y son
idénticas byte a byte; el inicio de sesión, correcto o fallido, nunca se comprime; y falla si se añade un método sin
`@Uncompressed` a las clases que devuelven tokens o archivos.

## 3. Criterios de terminado

```bash
./gradlew :core:test --tests '*BorradoEnBaseRestauradaIT' --tests '*CompresionRespuestasIT'   # 7 pruebas, 0 fallos
```
