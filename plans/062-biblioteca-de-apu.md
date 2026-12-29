# Plan 062: biblioteca de APU

- **Fecha:** 2026-12-28. **Estado:** hecho en la rama local `feat/biblioteca-apu`.
- **Origen:** segunda parte de la fase 3 de `roadmap/05-datos-del-sistema-y-copias.md`, en `thesis-docs`. Sigue al
  [`060`](060-bases-centrales-y-ejemplos-enlazados.md).
- **Fuera de alcance:** el motor y sus valores esperados; las pantallas; un filtro por origen en la búsqueda.
- **Revisión (2026-12-28):** insumos iguales del mismo documento, avisos ciertos, búsqueda por el comienzo de la
  palabra y borrado del central a la vez.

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

**Dos iguales del mismo documento.** La estancia trae el aditivo a 2.55 y a 13.97, y el cajetín octogonal a 1.00 y a
0.85; el código los distingue. Un insumo del proyecto que se copió del otro no vale por su texto: se copia el que nombra la
plantilla. Antes valía el primero que entró, y 30 plantillas dependían del orden. Entre bases distintas el texto sigue
bastando. Copiar una base entera sigue la misma regla (`IdentidadInsumo.deOtroDeLaMismaBase`): tener uno de los dos no deja
fuera al otro, y repetir la copia no añade nada.

**Si el administrador borra el central a la vez**, elegirlo para una fila o usar una plantilla daba un error (500, o 400 en
el lote): se guardaba el enlace a una fila que ya no existía. Ahora se bloquea antes de enlazar
(`InsumoRepository.bloquearCentrales`), después del proyecto, como al copiar una base; si ya no está, la copia entra sin
enlace.

| Si el administrador… | Al aplicar la plantilla |
|---|---|
| corrige el texto, el código o el precio del central | se copia como esté ahora |
| le cambia el tipo o la unidad | ya no cuenta como el mismo; se busca por texto |
| lo borra, o archiva su base | se busca por texto; si nadie más lo tiene, fila pendiente con aviso |
| cambia el nombre de una plantilla o la borra | la carga no la toca ni la repone |

**Avisos.** Si el proyecto tiene ese código en otro insumo, el motivo es `codigo-de-otro-insumo` y el mensaje nombra los dos.
Si no lo tiene, es `no-existe-en-base-proyecto` y dice que el insumo no está disponible en la base; antes nombraba a otro
insumo de otra base, que el usuario no tenía.

## Otro precio

Si el proyecto ya tiene el insumo a otro precio, **se mantiene el del proyecto** y se avisa con el motivo
`insumo-con-otro-precio`. Es un aviso por insumo y plantilla, no por fila. Lo da el mismo código al aplicar una plantilla,
varias a la vez y una de proyecto; esta última crea un proyecto sin insumos previos, así que hoy no llega a darlo. Al
aplicar una sola, la respuesta es 200 en vez de 201, como con los demás avisos.

```json
{ "insumoCodigo": "EQ-0001", "motivo": "insumo-con-otro-precio",
  "mensaje": "En tu proyecto, «Martillo neumático» (h) cuesta 6.125 y se usa ese precio. En la base de insumos cuesta 4.85",
  "insumoDescripcion": "Martillo neumático", "insumoUnidad": "h", "codigoProyecto": "MARTILLO",
  "precioProyecto": 6.125, "precioReferencia": 4.85 }
```

- `insumoCodigo` es el de la plantilla y `codigoProyecto` el que tiene en el proyecto. Los cinco campos que siguen a
  `mensaje` solo están con este motivo.
- `precioReferencia` es el de la base de la que se habría copiado. Si ya no hay ninguna, no se avisa: no hay con qué
  comparar.
- Puede salir junto a `insumo-con-codigo-derivado` para el mismo insumo.
- El mensaje no dice que el insumo «ya estaba»: en un lote sobre un proyecto vacío lo trae la primera plantilla.
- La SPA los resume en un aviso corto que se cierra solo, con «Ver detalle». El cambio de código no pide nada al usuario.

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

**Búsqueda** del usuario (`GET /plantillas-apu/busqueda`), decidida el 2026-12-28:

- Vale el comienzo de cada palabra: «excav» encuentra «excavación» y «110», «110mm». La consulta es la de
  `websearch_to_tsquery` con `:*` en cada palabra que no se excluye con un guion.
- Las que ya se encontraban con la palabra completa van primero y en su orden: añadir comienzos no saca ninguna de la
  primera página.
- **Si así no hay nada**, se busca otra vez comparando el nombre tal como está escrito, sin raíces: «eléctri», «desagü» y
  «contra», que el diccionario cambia o descarta. No usa el índice y cuesta unos 40 ms más, solo en ese caso y sin tocar el
  esquema. Con un guion no se intenta, porque «-losas» ya no excluiría «losa».
- Tiempos por la API, en local y con las 694 (mediana de 9): entre 11 y 17 ms, igual que antes; unos 50 ms cuando hay que
  buscar otra vez, y 83 ms si solo se excluye («-losa -tubo»), que ya tardaba eso.

  | Búsqueda | Antes | Ahora | Búsqueda | Antes | Ahora |
  |---|---|---|---|---|---|
  | excav | 0 | 20 | hormigon 210 | 8 | 11 |
  | excavaciones | 0 | 20 | pvc 3/4" | 2 | 3 |
  | 110 | 5 | 14 | eléctri | 0 | 17 |
  | instal | 6 | 69 | desagü | 0 | 6 |
  | tubo | 7 | 83 | contra | 0 | 15 |
  | tubería pvc 110 | 2 | 4 | excavación, 110mm, 1/2" | 20, 7, 30 | igual |

- **De un texto largo se usan los primeros 255 caracteres**, sin partir una palabra (2026-12-29). No se rechaza: el
  documento tiene nombres de unos 540 caracteres y los de la biblioteca se cortan en 255, así que pegar el nombre entero
  no encontraba nada y ahora sí. No hace falta contar palabras.
- **El orden lo da `ts_rank`**, no `ts_rank_cd`, que tardaba 100 veces más con muchas palabras: 40 ya pasaban de 1 s. De 90
  búsquedas comparadas, 87 dan la misma primera página, dos cambian el orden y una cambia algún resultado.

  | Peor caso, con las 694 | Antes | Ahora |
  |---|---|---|
  | «de» 1300 veces | 33,8 s | 0,09 s |
  | «a or b…» 650 veces | 20 s | 0,05 s |
  | 40 exclusiones, «-z -z…» | 1,9 s | menos de 0,17 s |
  | Lo peor que se halló en 255 caracteres, 85 exclusiones | — | 0,17 s |

- **Un guion entre espacios no excluye** (2026-12-29); pegado a la palabra, «-losa», sí. Al pegar su nombre no salían 23 de
  las 694; ahora salen todas. Una se llama «Sum. inst. bomba 1 -motor…»: si la búsqueda es el nombre exacto de una
  plantilla, ese guion tampoco excluye. La tabla de arriba no cambia.
- La lista completa (`GET /plantillas-apu`, sin paginar) son 219 KB y unos 75 ms.

Límites conocidos:

- «hormigón» no encuentra los que dicen «HS».
- A igual relevancia, el orden es alfabético: con «excavación» sale primero un desalojo.
- La lista del administrador busca por texto contenido, con tildes.
