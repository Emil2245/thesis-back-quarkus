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

**Enlace.** `insumo.insumo_central_id` apunta del insumo de un ejemplo al de su base central.

- Se vacía solo si se borra el central (`ON DELETE SET NULL`).
- Un disparador rechaza un enlace a un insumo que no sea de una base CENTRAL. Está en la base porque el enlace lo escriben
  las semillas, que son SQL y no pasan por ningún servicio; un `CHECK` no puede mirar otra tabla.
- La copia de un proyecto no lo hereda, y ninguna ruta de la API lo muestra ni lo cambia.

**Ejemplos.** Se aplican las 46 correcciones de la fase 1:

- salen 24 insumos de Tulcán que ninguna fila usaba;
- se completan 11 descripciones cortadas de la estancia, en el insumo y en su fila.

Además, quedan vacíos los 2 340 precios de fila de Tulcán, todos iguales al del insumo. El precio de cada insumo lleva
también la fecha de publicación; antes era el día de la carga. Las erratas del original se conservan.

**Cinco insumos no están en ninguna base central** y quedan sin enlace: `EQ-0005` de cubiertas, que es una herramienta
menor escrita como equipo, y cuatro montos deducidos de la estancia. El motivo está en `semillas/datos/fuentes.json`.

**Unidades.** El catálogo pasa de 11 a 29 y tiene todas las publicadas. `m²`, `m³` y `m³·km` se sustituyen por `m2`, `m3` y
`m3-km`, que es como las escriben los documentos y los botones de la pantalla de insumos. Nada más usa esa tabla: ninguna
ruta la publica. `gal` y `gln`, `rollo` y `roll` o `l`, `lt` y `litro` están todas, porque un dato publicado no se cambia.

## Carga

| Script | Qué carga | Necesita |
|---|---|---|
| `scripts/cargar-catalogo.sh <psql…>` | `semillas/catalogo/`: bases centrales y plantillas de APU | Las migraciones |
| `scripts/cargar-ejemplos.sh <correo> <psql…>` | `semillas/ejemplos/`: los tres proyectos | El catálogo y un SUPER_ADMIN |

- Cada uno va en una transacción. Repetirlo no duplica nada.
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
- Se detiene si hay códigos repetidos, insumos sin usar o un precio de fila igual al del insumo.
- El número `n` de un insumo da su identificador y el de su central. Uno publicado no se cambia ni se reutiliza.

## Lo que espera la segunda parte

- **`semillas/datos/ortografia.csv`:** si existe, `generar` lo aplica a las bases centrales y nunca a los ejemplos.
  Columnas: `tabla,clave,campo,valor_actual,valor_correcto,fuente`. Se detiene si el valor actual no es el que hay. Las
  filas `apu` son para la biblioteca y hoy se ignoran.
- **Biblioteca de APU:** `sql_plantillas` recibe una lista de plantillas con el formato de `plantillas-apu.json`. Falta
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
| Códigos repetidos dentro de una base | 0 | `CatalogoSeedIT` |
| Las 53 líneas de las 12 plantillas | Su insumo, en la base de Tulcán | `CatalogoSeedIT` |
| Repetir la carga tras los cambios de un administrador | Nada cambia | `CatalogoSeedIT` |
| Catálogo sin cuentas ni ejemplos | Se carga | `CatalogoSeedIT` |
| La copia de un ejemplo | Igual, sin enlaces | `CopiaDeProyectoIT` |

## Para las fases siguientes

- **Fase 4:** el enlace da el insumo central; `updated_at` ya trae la fecha del precio.
- **Fase 6:** `scripts/ejemplos.sh` de `thesis-deploy` debe llamar antes a `cargar-catalogo.sh`. Si no, los ejemplos fallan.
