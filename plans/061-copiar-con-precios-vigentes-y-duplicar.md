# Plan 061: copiar ejemplos con precios vigentes y duplicar proyectos propios

- **Fecha:** 2026-12-28. **Estado:** hecho en la rama local `feat/datos-y-copias`.
- **Origen:** fase 4 del plan `roadmap/05-datos-del-sistema-y-copias.md` de `thesis-docs`, que fija el contrato.
- **Dentro:** `proyecto/ejemplo`, `CopiaDeVersion`, `CopiaBaseService`, `VistasCronogramaService` y la bitácora.
- **Fuera de alcance:** el motor, sus valores esperados y las tolerancias; las plantillas de APU y `semillas/`; las
  plantillas de proyecto, que se retiran en la fase 5.

## Contexto

La copia de un ejemplo llevaba los precios del ejemplo, aunque la base central tuviera otros. Un proyecto propio no se
podía copiar. Al copiar dos bases centrales a un proyecto, la segunda perdía los insumos cuyo código ya existía.

## Rutas

| Ruta (`/api/v1`) | Quién | Precios |
|---|---|---|
| `POST /proyectos-ejemplo/{id}/copias` | cualquier sesión, si el ejemplo está ofrecido | los vigentes de la base central |
| `POST /proyectos/{id}/copias` | solo su dueño, también si es administrador | los del original |

- Entra `{ "nombre"?, "contenido"?: "TODO" | "ESTRUCTURA" }`. Sin nombre queda el del original; sin contenido, `TODO`.
- Sale 201 con `{ proyecto, preciosActualizados, insumosSinBaseCentral }`. En los propios los dos números son 0.
- Un proyecto ajeno y uno que no existe dan el mismo 404. Otro `contenido` es un 400 `validacion`.

## Precios vigentes

`PreciosVigentesService` da a cada insumo enlazado el precio y la fecha de su central. Conserva los suyos si no tiene
enlace, si la base está archivada o si cambió el tipo o la unidad (`IdentidadInsumo`). El código y la descripción no
cambian. Una fila con el precio fijado a mano lo conserva.

- **Se recalcula solo si algún precio cambió**, con `RecalculoService`. Si no, los importes pasan tal cual.
- **Todos los precios salen de una sola consulta.** Un cambio simultáneo en la base central se ve entero o no se ve.
- **Borrar una base central** a la vez que se copia: quien llega segundo espera. `InsumoRepository.bloquearCentrales`
  bloquea las bases y después los insumos centrales con `FOR KEY SHARE`, que no choca con un cambio de precio. Cuentan
  los centrales de los insumos del proyecto y los de la base personal que algún APU usa directamente.

**Cronograma.** Está «desactualizado» si el total o la huella del presupuesto no son los que se revisaron. Un recálculo
cambia los dos, y la copia nacería con un aviso que su dueño no provocó. `recalcularConservandoRevision` vuelve a
tomar la revisión de los cronogramas que estaban al día; el que ya estaba desactualizado en el original sigue así.

## Qué lleva cada copia

| | Ejemplo, `TODO` | Propio, `TODO` | `ESTRUCTURA`, los dos |
|---|---|---|---|
| Insumos, parámetros y regla de redondeo | sí | sí | sí |
| Versiones | todas | todas | la vigente, como versión 1 |
| Capítulos, rubros y APU | sí | sí | sí |
| Cantidades de obra y totales | sí | sí | en 0 |
| Cronograma | sí | sí | no |
| Notas de la versión | sí | sí | no |
| Firmantes | no | sí | no |
| Marca «disponible para copiar» y exportaciones | no | no | no |

Los firmantes de un ejemplo son personas de otra cuenta; los de un proyecto propio, del mismo usuario. Un insumo de la
base personal usado directamente se vuelve del proyecto nuevo, con su precio.

Con `ESTRUCTURA`, exportar se bloquea mientras haya cantidades en 0. El cronograma se crea después, como en cualquier
proyecto. Con las cantidades originales puestas, el total es el del original.

## Copiar una base a un proyecto

`CopiaBaseService` reconoce el insumo por su enlace o su identidad, como las plantillas:

- **El mismo, aunque tenga otro código**, se omite y el proyecto conserva el suyo, con su precio. Entre Tulcán y la
  estancia son 17. Sin enlace y con otro código solo vale si hay uno en el proyecto y uno en la base: entre dos iguales
  no se sabe cuál es. Hasta el 2026-12-29 no se miraba la base, y de dos insumos iguales a 1.10 y 9.90 se perdía el
  segundo si el proyecto ya tenía el primero.
- **Cada insumo del proyecto es el mismo que uno solo de la base.** Si la base trae `A` y `A (2)` iguales y el proyecto
  tiene `A (2)`, ese es el suyo y el `A` entra con su precio. Primero cuentan los enlaces, luego el código, los
  derivados y, al final, el texto.
- **Solo cuenta lo que había antes de la copia.** Dos insumos iguales de la misma base entran los dos, también si el
  proyecto ya tenía uno de ellos ([`062`](062-biblioteca-de-apu.md)).
- **Otro distinto con el mismo código** entra con uno derivado, `EQ-0001 (2)`.

**Las tres bases centrales.** Una sola en un proyecto vacío, o la de la estancia después de otra, dan lo mismo que antes
del cambio. Solo cambia copiar cubiertas después de otra: trae dos aguas (0.32 y 0.22) y dos amoladoras (1.55 y 1.45),
las otras una de cada, y las cuatro se omitían con su precio. Ahora entran. En el orden Tulcán, cubiertas y estancia, el
agua y la amoladora de la última también entran, porque el proyecto ya tiene tres de cada: de 621, 21 y 589 copiados se
pasa a 621, 25 y 591. Repetir las tres no añade nada.

La respuesta es `{ copiados, omitidos, copiadosConOtroCodigo, omitidosConOtroCodigo }`. `omitidos` son los códigos en la
base; las otras dos listas llevan `{ codigoBase, codigoProyecto, descripcion }`.

La operación bloquea el proyecto, porque dos a la vez elegirían el mismo código derivado, y después los insumos
centrales de los que copia. Si alguien los estaba borrando, espera: la base borrada es un 404, un insumo central borrado
no entra y el que otro proyecto había copiado de él entra sin enlace.

Límite: un insumo sin enlace al que el usuario cambió la descripción ya es otro, y al copiar la base de nuevo entra el
original como `(2)`.

Límite: si el administrador borró de la base central uno de dos insumos iguales, el que el proyecto había copiado de él
queda sin enlace. Al copiar la base otra vez, el que sigue en ella se reconoce por el texto y se omite. La respuesta dice
con qué código está en el proyecto (`omitidosConOtroCodigo`), pero no que el precio es otro.

**Borrar una base central archivada** quita el enlace de los insumos copiados. Si a la vez alguien importa un CSV que los
cambia, cada operación espera a la otra y PostgreSQL cancela una. Era un 500; ahora es un 409 `operacion-simultanea` que
pide intentarlo de nuevo, en cualquier ruta donde ocurra. No se guarda nada y repetirla basta. Quien convierte fallos de
la base en un 400, como el CSV y las plantillas en lote, lo deja pasar (`GlobalExceptionMapper.esInterbloqueo`).

## Velocidad

Al copiar, PostgreSQL supone que la versión recién creada tiene una fila. Con 818 APU, los `join` para hallar los padres
nuevos cruzaban a veces todas las filas con todas. `CopiaDeVersion` lee ahora los identificadores nuevos una vez por
sentencia, a un mapa `jsonb`. Si faltara una clave, la copia falla en vez de perder la fila.

Medido en local, con PostgreSQL a 1,5 CPU y Core empaquetado con 2, cuatro veces cada caso (segundos):

| Copia | 11 APU, 2 versiones | 298 APU | 818 APU |
|---|---:|---:|---:|
| Ejemplo, sin cambios de precio | 0,21–0,77 | 0,52–0,69 | 0,84–1,03 |
| Ejemplo, todos los precios cambiados | 0,49–0,90 | 2,51–3,05 | 4,33–4,79 |
| Propio | 0,14–0,15 | 0,43–0,46 | 0,71–0,94 |
| Estructura de un ejemplo, sin cambios | 0,14–0,17 | 0,43–0,48 | 0,71–0,90 |
| Estructura de un ejemplo, todos cambiados | 0,25–0,31 | 2,20–2,34 | 3,85–3,97 |

Antes del mapa, duplicar el de 818 APU tardaba entre 2,69 y 3,01 s.

## Bitácora

`proyecto.duplicado` guarda además `origen` (`ejemplo` o `propio`), `contenido` y `preciosActualizados`.

## Criterios de terminado

```bash
./gradlew :core:test --tests '*ejemplo*' --tests '*CopiaDeVersionIT' --tests '*InsumoEnlazadoIT' --tests '*CopiaBaseIT' \
  --tests '*VistasCronograma*' --tests 'ec.uce.propuestas.usuario.audit.*'   # BUILD SUCCESSFUL
```

| Comprobación | Esperado | Prueba |
|---|---|---|
| Copiar con los mismos precios | 395115.3155, 603591.86, 567376.32 y 3299999.905614, sin recalcular | `PreciosDeLaCopiaIT` |
| Un precio central cambiado | Los mismos importes que al editarlo a mano | `PreciosDeLaCopiaIT` |
| Central borrado, archivado, o con otro tipo o unidad | Conserva el precio y se cuenta | `PreciosDeLaCopiaIT` |
| Fila con precio fijado | Lo conserva | `PreciosDeLaCopiaIT` |
| Cambiar precios mientras se copia | Todos de antes o todos de después | `PreciosDeLaCopiaIT` |
| Dueño, otro usuario, administrador y proyecto inexistente | 201 el dueño; el resto, 404 | `DuplicarProyectoIT` |
| Estructura, hasta completar las cantidades | El total original | `DuplicarProyectoIT` |
| Ejemplo retirado o dueño dado de baja | 404 | `ProyectoEjemploResourceIT` |
| Copiar dos bases con códigos repetidos | Entra todo lo que el proyecto no tenía | `InsumoEnlazadoIT` |
| Mismo insumo con otro código | Se omite y la respuesta dice cuál es | `CopiaBaseIT`, `InsumoEnlazadoIT` |
| Dos copias de base a la vez; borrar el central mientras se copia | Códigos distintos; 200 o 404, nunca 500 | `CopiaBaseIT` |
| De dos iguales en la base, el proyecto tiene uno | Entra el otro, con su precio; repetir no añade nada | `CopiaBaseIT` |
| Tulcán, cubiertas y estancia, dos veces | 621, 25 y 591; después, 0 | `InsumoEnlazadoIT` |
| Dos iguales en la base y uno en el proyecto, con el código de uno de ellos | Entra el otro, con su precio | `CopiaBaseIT` |
| Borrar una base mientras otra operación tiene sus insumos | 409 `operacion-simultanea`; al repetir, 204 | `CopiaBaseIT` |
| Importar un CSV o agregar plantillas que se cruzan con otra operación | 409 `operacion-simultanea` | `ImportacionInsumoCsvIT`, `PlantillaLoteResourceIT` |
| Duplicar mientras se editan los parámetros | La copia lleva los nuevos | `DuplicarProyectoIT` |
