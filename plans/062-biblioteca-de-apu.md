# Plan 062: biblioteca de APU

- **Fecha:** 2026-12-28. **Estado:** hecho en la rama local `feat/biblioteca-apu`.
- **Origen:** segunda parte de la fase 3 de `roadmap/05-datos-del-sistema-y-copias.md`, en `thesis-docs`. Sigue al
  [`060`](060-bases-centrales-y-ejemplos-enlazados.md).
- **Fuera de alcance:** el motor y sus valores esperados; las pantallas; un filtro por origen en la búsqueda.

## Contexto

Había 12 plantillas de APU escritas a mano, sin decir de dónde salían. Los tres documentos publicados tienen 1127 APU en
su versión vigente, ya comprobados contra el original. Kevin aprobó el 2026-12-28 usarlos como biblioteca, corregir su
escritura y avisar cuando un proyecto ya tiene un insumo a otro precio.

## Qué entra

| Documento | APU | Distintos | Fuera | Plantillas |
|---|---|---|---|---|
| Centro Médico Tulcán (`COTO-CSB-TU-2025-001`) | 298 | 292 | 0 | 292 |
| Cubiertas UPEC (`LICO-UPEC-2026-004`) | 11 | 11 | 0 | 11 |
| Estancia académica UPEC (`RE-CEP-UPEC-2025-014`) | 818 | 417 | 26 | 391 |

- **Repetidos.** Dos APU con el mismo nombre, unidad, insumos, cantidades, rendimientos y herramienta menor son uno. Entra
  el primero, con su código. No cuentan mayúsculas, tildes ni espacios.
- **Fuera**, con su motivo en `fuera_de_la_biblioteca` de `semillas/datos/fuentes.json`: 20 paquetes cerrados de esa obra
  y 6 fichas con defectos que el documento no permite arreglar.
- **Dos pares comparten nombre y unidad** y tienen otra composición: «Desalojo de escombros» y «Masillado y alisado de
  pisos», de Tulcán y de la estancia. Los distingue el origen.
- Las 12 anteriores se retiran del catálogo. La carga no las borra de una base que ya las tuviera.

## Cómo se construyen

`genera_semillas.py generar` las saca de los APU de `semillas/datos/`. No hay un archivo de plantillas.

- **Escritura.** `semillas/datos/ortografia.csv` tiene 525 correcciones, con su fuente. Se aplican a las bases centrales y
  a la biblioteca. Los ejemplos quedan como el documento publicado.
- **Nombres cortados** por el documento: se quita el trozo suelto y no se completan.
- **Herramienta menor.** Si el APU hereda la del proyecto, la plantilla también. Si tiene la suya, la lleva. Si no tenía, o
  era del 0 %, lleva `sinHerramientaMenor`.
- **APU 7 de cubiertas.** Trae la herramienta menor escrita como equipo, `EQ-0005`. En la plantilla es una herramienta
  menor de 1.4679 % (`herramienta_menor_en_la_biblioteca`), y da el mismo costo directo, 9.76.
- **Identificador.** Fijo: el documento y un resumen del código del APU. No depende del orden de los datos.
- El generador se detiene si una plantilla usa un insumo que no está en su base central, si se excluye un APU que no existe
  o si una fila fija su precio.

## Contenido de `snapshot_secciones`

```json
{ "origen": { "proyecto": "Cubiertas UPEC", "proceso": "LICO-UPEC-2026-004", "apu": "1" },
  "secciones": [ { "tipo": "EQUIPO", "lineas": [
    { "esHerramientaMenor": true },
    { "insumoCentralId": "0192f6c4-7c8a-7abc-8102-020000000001", "insumoCodigo": "EQ-0001",
      "insumoDescripcion": "Martillo neumático", "insumoUnidad": "h", "cantidad": "1", "rendimiento": "0.3" } ] } ] }
```

- **`nombre`** es el del APU, y `descripcion_rubro` queda vacía para no repetirlo. Al agregar varias a la vez, el rubro toma
  el nombre.
- **`origen`** sale en la lista, la búsqueda, el detalle y la lista del administrador. Las demás plantillas no lo tienen.

## Qué insumo usa

`insumoCentralId` es el `public_id` del insumo central. Hace falta porque dos bases usan el mismo código para insumos
distintos: `EQ-0001` es un martillo en cubiertas y una retroexcavadora en la estancia. También lo guardan las plantillas
personales, las de proyecto y las que crea el administrador, si su insumo está enlazado.

1. En el proyecto: el que se copió de ese central. Después, como antes: por código, código derivado o texto. Vale el texto
   de la plantilla y el que tenga ahora el central.
2. Ese insumo central, si su base no está archivada. Después, las demás bases, por texto.
3. Si no hay ninguno, la fila queda pendiente, con precio 0 y aviso.

| Si el administrador… | Al aplicar la plantilla |
|---|---|
| corrige el texto, el código o el precio del central | se copia como esté ahora |
| le cambia el tipo o la unidad | ya no cuenta como el mismo; se busca por texto |
| lo borra, o archiva su base | se busca por texto; si nadie más lo tiene, fila pendiente con aviso |
| cambia el nombre de una plantilla o la borra | la carga no la toca ni la repone |

## Otro precio

Si el proyecto ya tiene el insumo a otro precio, **se mantiene el del proyecto** y se avisa con el motivo
`insumo-con-otro-precio`. Es un aviso por insumo y plantilla, no por fila. Lo da el mismo código al aplicar una plantilla,
varias a la vez y una de proyecto; esta última crea un proyecto sin insumos previos, así que hoy no llega a darlo. Al
aplicar una sola, la respuesta es 200 en vez de 201, como con los demás avisos.

```json
{ "insumoCodigo": "EQ-0001", "motivo": "insumo-con-otro-precio",
  "mensaje": "«Martillo neumático» (h) ya estaba en el proyecto a 6.125 y se mantiene. En la base de insumos cuesta 4.85",
  "insumoDescripcion": "Martillo neumático", "insumoUnidad": "h", "codigoProyecto": "MARTILLO",
  "precioProyecto": 6.125, "precioReferencia": 4.85 }
```

- `insumoCodigo` es el de la plantilla y `codigoProyecto` el que tiene en el proyecto. Los cinco campos que siguen a
  `mensaje` solo están con este motivo.
- `precioReferencia` es el de la base de la que se habría copiado. Si ya no hay ninguna, no se avisa: no hay con qué
  comparar.
- Puede salir junto a `insumo-con-codigo-derivado` para el mismo insumo.

## Despliegue

Los esquemas de respuesta de la SPA son estrictos (`.strict()`): rechazan `origen` y los campos nuevos de la
advertencia. **La SPA y Core se despliegan juntos.**

## Criterios de terminado

```bash
python3 scripts/genera_semillas.py generar --comprobar   # 7 archivos, al día
./gradlew test                                           # BUILD SUCCESSFUL
```

| Comprobación | Esperado | Prueba |
|---|---|---|
| Plantillas | 292, 11 y 391; ninguna repetida ni con precios | `BibliotecaDeApuIT` |
| Cada línea | Un insumo central de su documento, con el mismo tipo, código, texto y unidad | `BibliotecaDeApuIT` |
| Costo directo en un proyecto vacío, con la regla de redondeo de su documento | El del original en las 694, sin avisos | `BibliotecaDeApuIT` |
| Aplicadas sobre una copia de su ejemplo | Ningún insumo nuevo ni aviso, y el mismo costo | `BibliotecaDeApuIT` |
| Dos bases con el mismo código | Cada plantilla usa el de la suya | `BibliotecaDeApuIT` |
| Insumo del proyecto a otro precio, con otro código | Se mantiene y hay un aviso | `BibliotecaDeApuIT` |
| Central corregido, borrado | Se copia como esté; fila pendiente con aviso | `BibliotecaDeApuIT` |
| Plantilla personal y de proyecto hechas desde un ejemplo | Encuentran los insumos corregidos | `BibliotecaDeApuIT` |
| Correcciones en las bases centrales, no en los ejemplos | 147, 18 y 121 insumos con otro texto | `EjemplosYBaseCentralIT` |
| Repetir la carga tras los cambios de un administrador | Nada cambia | `CatalogoSeedIT` |

**Con la regla de redondeo por defecto**, 150 de las 694 dan otro costo directo, todas de la estancia y como mucho por
0.03. Ese documento redondea cada fila a 4 decimales y la regla por defecto, a 2. No es un error de la plantilla.

**Búsqueda**, medida en local con las 694: la lista completa (`GET /plantillas-apu`, sin paginar) son 219 KB y unos 75 ms;
una página de 20 de `/plantillas-apu/busqueda`, 7 KB o menos y unos 20 ms. Límites conocidos:

- «110» no encuentra «110mm»: número y unidad pegados son una sola palabra. Les pasa a 185 nombres.
- «hormigón» no encuentra los que dicen «HS».
- A igual relevancia, el orden es alfabético: con «excavación» sale primero un desalojo.
