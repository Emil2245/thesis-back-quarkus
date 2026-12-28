# Plan 060: bases centrales por documento y ejemplos enlazados

- **Fecha:** 2026-12-28. **Estado:** primera parte hecha en la rama local `feat/datos-y-copias`. Falta la biblioteca de
  APU y las correcciones de escritura, que esperan una decisión de Kevin.
- **Origen:** fase 3 del plan `roadmap/05-datos-del-sistema-y-copias.md` de `thesis-docs`.
- **Fuera de alcance:** el motor, sus valores esperados y las tolerancias; tomar el precio vigente al copiar un ejemplo
  (fase 4); los despliegues (fase 6).

## Contexto

Había una base central de 93 insumos de Tulcán, y los insumos de los ejemplos no decían de dónde salían. Tulcán llevaba
además el precio escrito en cada fila de APU, así que cambiar el del insumo no habría tenido efecto.

## Cambios

**Bases centrales.** Una por documento publicado: Tulcán, 621 insumos; cubiertas de la UPEC, 25; estancia de la UPEC, 607.
Sustituyen a la de 93, que está entera dentro de la de Tulcán. La fecha de cada precio es la de publicación del proceso.
No se unen porque 17 insumos aparecen en más de un documento con precios distintos, y los totales publicados cambiarían.
La de Tulcán se carga primero: es la más antigua y en ella buscan sus insumos las 12 plantillas de APU.

**Enlace.** `insumo.insumo_central_id` apunta del insumo de un proyecto al de la base central del que se copió. Lo llevan
los ejemplos y también lo que se trae después: al copiar un proyecto o una base, al elegir un insumo y al aplicar una
plantilla. Solo sirve para reconocerlo; **no trae ningún cambio del central**, salvo el precio al copiar un
ejemplo ([061](061-copiar-con-precios-vigentes-y-duplicar.md)).

- **Por qué hace falta.** Sin él, un insumo se reconoce por tipo, descripción y unidad. Al corregir la escritura de una
  base central, la plantilla nombra el texto nuevo, el proyecto tiene el antiguo y aparecía repetido, `CMT-OF-0002 (2)`.
- **Se busca primero por el enlace**, siempre que el tipo y la unidad sigan iguales en los dos. Después, como antes.
- **Se quita** si el usuario cambia en su proyecto la descripción o la unidad hasta hacer de él otro insumo. Mayúsculas,
  tildes y espacios no cuentan (`IdentidadInsumo`). Así, un cemento convertido en arena no vuelve a pasar por cemento.
- Se vacía solo si se borra el central (`ON DELETE SET NULL`).
- Un disparador rechaza un enlace a un insumo que no sea de una base CENTRAL. Está en la base porque el enlace
  también lo escriben las semillas, que son SQL y no pasan por ningún servicio; un `CHECK` no puede mirar otra tabla.
- Ninguna ruta de la API lo muestra.

**Fecha del precio.** `insumo.updated_at` dice cuándo se puso el precio. Al traer un insumo de otra base conserva la de esa
base, y solo cambia si cambia el precio: ni guardar sin cambios ni corregir el texto la renuevan. La usan el aviso de
precio de más de 90 días y su filtro. Consecuencia: confirmar un precio antiguo sin cambiarlo no quita el aviso.

**Ejemplos.** Se aplican las 46 correcciones de la fase 1:

- salen 24 insumos de Tulcán que ninguna fila usaba;
- se completan 11 descripciones cortadas de la estancia, en el insumo y en su fila.

Además, quedan vacíos los 2 340 precios de fila de Tulcán, todos iguales al del insumo. El precio de cada insumo lleva
también la fecha de publicación; antes era el día de la carga. Las erratas del original se conservan.

**Cinco insumos no están en ninguna base central** y quedan sin enlace: `EQ-0005` de cubiertas, que es una herramienta
menor escrita como equipo, y cuatro montos deducidos de la estancia. El motivo está en `semillas/datos/fuentes.json`.

**Unidades.** El catálogo pasa de 11 a 29 y tiene todas las publicadas. `m²`, `m³` y `m³·km` se sustituyen por `m2`, `m3` y
`m3-km`, que es como las escriben los documentos y los botones de la pantalla de insumos. Ninguna ruta publica la tabla:
sirve para comprobar los datos que se cargan. `gal` y `gln`, `rollo` y `roll` o `l`, `lt` y `litro` están todas, porque un
dato publicado no se cambia.

## Carga

| Script | Qué carga | Necesita |
|---|---|---|
| `scripts/cargar-catalogo.sh <psql…>` | `semillas/catalogo/`: bases centrales y plantillas de APU | Las migraciones |
| `scripts/cargar-ejemplos.sh <correo> <psql…>` | `semillas/ejemplos/`: los tres proyectos | El catálogo y un SUPER_ADMIN |

- Cada uno va en una transacción. Repetirlo no duplica nada.
- Salen con 0 solo si `psql` llegó a la última línea (`scripts/enviar-sql.sh`). Un envío cortado entre dos sentencias
  terminaba con 0 sin haber guardado nada.
- **Sin catálogo, los ejemplos fallan** y dicen qué falta. Cargarlos sin enlaces sería peor: un ejemplo ya cargado no se
  vuelve a tocar, así que nunca los tendría.
- Una base central que ya está no se toca: ni sus precios ni los insumos que falten.
- Una base o una plantilla que un administrador borró no se repone. Se sabe por el evento `borrar` de `log_actividad`. Lo
  borrado a mano por SQL no consta ahí y sí volvería.
- Si el administrador borró una base central, el ejemplo se carga igual, sin esos enlaces.
- Corregir un precio nuestro en una base ya instalada no lo hace la carga. Se escribe aparte y con el precio anterior:
  `SET precio_unitario = nuevo WHERE … AND precio_unitario = anterior`. Así no pisa el de un administrador.

## Generador

`scripts/genera_semillas.py` sustituye a `genera_semilla_proyecto.py`.

- **`generar`** convierte `semillas/datos/` en los SQL de `catalogo/` y `ejemplos/`. No usa ninguna base y da siempre los
  mismos bytes. Con `--comprobar` solo dice si están al día; lo ejecuta `SemillasAlDiaTest`.
- **`extraer`** saca los CSV de un proyecto cargado en una base local ([`055`](055-proyectos-de-ejemplo.md)).
- Se detiene ante un dato mal escrito y dice archivo, fila y motivo: celdas vacías o de otro tipo, precios que no sean
  mayores que 0, códigos o números repetidos, y referencias a un APU, capítulo, versión o insumo que no exista. También si
  un texto no está en NFC; `MO-0032` de la estancia traía la tilde como carácter aparte y se corrigió.
- **El número `n` de un insumo** da su identificador y el de su central. Uno publicado no se cambia ni se reutiliza:
  - `extraer` conserva el de cada código y anota los retirados en `retirados.csv`, que se crea la primera vez;
  - `generar` no admite huecos sin anotar;
  - al cargar un ejemplo, cada enlace debe unir dos insumos con el mismo código. Si no, la carga falla y dice cuáles.

## Lo que espera la segunda parte

- **`semillas/datos/ortografia.csv`:** si existe, `generar` lo aplica a las bases centrales y nunca a los ejemplos.
  Columnas: `tabla,clave,campo,valor_actual,valor_correcto,fuente`. Se detiene si el proceso, la tabla, el campo
  o el código no existen, o si el valor actual no es el que hay. Las filas `apu` son para la biblioteca: hoy se comprueban y
  no se aplican. La fila de `MO-0032` del archivo preparado hay que pasarla a NFC.
- **Biblioteca de APU:** `sql_plantillas` recibe una lista de plantillas con el formato de `plantillas-apu.json`. Cada
  una puede llevar `sinHerramientaMenor` y `origen` (`proceso` y `apu`), que quedan en `snapshot_secciones`; una clave
  desconocida o un insumo que no esté en ninguna base central detienen el generador. Falta
  construir esa lista con los APU de los ejemplos y decidir si se quitan las 12 actuales. Se carga plantilla por
  plantilla, así que ampliar la lista añade solo las nuevas a una base que ya tenga el catálogo.

## Criterios de terminado

```bash
python3 scripts/genera_semillas.py generar --comprobar   # 7 archivos, al día
./gradlew test                                           # BUILD SUCCESSFUL
```

| Comprobación | Esperado | Prueba |
|---|---|---|
| Totales, guardados y recalculados con los precios de la base central | 395115.3155, 603591.86, 567376.32 y 3299999.905614 | `EjemplosYBaseCentralIT`, `ProyectosUpecSeedIT` |
| Insumos enlazados | 621 de 621, 25 de 26 y 607 de 611, iguales a su central | `EjemplosYBaseCentralIT` |
| Precios de fila fijados | 0 | `EjemplosYBaseCentralIT` |
| El mismo insumo con dos códigos y el mismo precio, dentro de una base | 0 | `CatalogoSeedIT` |
| Las 53 líneas de las 12 plantillas | Su insumo, en la base de Tulcán | `CatalogoSeedIT` |
| Repetir la carga tras los cambios de un administrador | Nada cambia | `CatalogoSeedIT` |
| Catálogo sin cuentas ni ejemplos | Se carga | `CatalogoSeedIT` |
| La copia de un ejemplo | Igual, también en los enlaces | `CopiaDeProyectoIT` |
| Corregir el texto de los 1253 centrales y resolverlos en cada copia | Ningún insumo repetido | `InsumoEnlazadoIT` |
| Fecha del precio al traer, corregir el texto y cambiar el precio | Solo cambia en el último caso | `InsumoEnlazadoIT` |
| Dos números intercambiados con el catálogo ya cargado | La carga falla | `EjemplosYBaseCentralIT` |
| Datos mal escritos | Archivo, fila y motivo | `GeneradorDeSemillasTest` |
| Envío cortado | El script no sale con 0 | `ScriptsDeCargaTest` |

## Para las fases siguientes

- **Fase 4:** hecha en el [061](061-copiar-con-precios-vigentes-y-duplicar.md).
- **Fase 6:** `scripts/ejemplos.sh` de `thesis-deploy` debe llamar antes a `cargar-catalogo.sh`. Si no, los ejemplos fallan.
