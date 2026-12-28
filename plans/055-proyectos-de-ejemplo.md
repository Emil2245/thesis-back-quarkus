# 055 — Proyectos de ejemplo que cualquiera puede copiar

- **Estado:** hecho (2026-12-23), en la rama local `fix/redondeo-oficial`.
- **Origen:** etapa 6 de `thesis-docs/plan/roadmap/04-ejemplos-y-velocidad.md`.
- **Fuera de alcance:** pantallas, copiar proyectos no marcados (ni propios ni ajenos), motor y V001–V034.

## Parte 1. Los ejemplos salen de Flyway

Un proyecto no es esquema: como migración quedaría fijo para siempre, se cargaría en cada base de prueba y no se
podría omitir. V035 y V036 solo existían en esta rama, así que se retiran.

Desde el [060](060-bases-centrales-y-ejemplos-enlazados.md) están en `semillas/ejemplos/`, se generan de
`semillas/datos/` y necesitan antes el catálogo.

| Archivo de `semillas/ejemplos/` | Proyecto | Total |
|---|---|---|
| `01-cmt-2023.sql` | Tulcán, 298 APU, sin sus tres firmantes | 395115.3155 |
| `02-lico-upec-2026-004.sql` | Cubiertas UPEC, dos versiones de 11 APU | 603591.86 y 567376.32 |
| `03-re-cep-upec-2025-014.sql` | Estancia académica, 818 APU | 3299999.905614 |

**Cargarlos.** Una vez, con las migraciones aplicadas:

```bash
scripts/cargar-ejemplos.sh <correo del administrador> <psql con su conexión…>
```

- Los tres van en una transacción cuyo `COMMIT` viaja al final: si se corta la conexión no queda nada.
- Un ejemplo ya cargado, o un código que la cuenta ya tenga, no se repite ni se toca, aunque se haya editado o
  desmarcado. Dos cargas simultáneas se esperan.
- Si la cuenta no existe, no es SUPER_ADMIN o está desactivada, falla y lo dice.
- La cuenta viaja en el parámetro de sesión `ejemplos.cuenta`; cada semilla es un solo bloque `DO`, así que las
  pruebas ejecutan el mismo archivo por JDBC.
- `99-comprobar.sql` va al final y dice cuántos se pueden copiar. Uno que su dueño desmarcó solo se avisa.
  Si está en una cuenta que ya no es SUPER_ADMIN activa, o si otro proyecto sin marcar ocupa su código, falla (sale
  con 3) y no carga nada.

**Regenerarlos.** Hace falta si cambian el motor, una tabla copiada o la huella del presupuesto; lo avisa
`ProyectosUpecSeedIT`. Con una base donde estén cargados y ya recalculados:

```bash
Q="docker exec -i <contenedor> psql -U <usuario> -d <base>"; C="--cuenta admin@uce.edu.ec"
python3 scripts/genera_semillas.py extraer 01-cmt-2023 CMT-2023 $C --psql "$Q"
python3 scripts/genera_semillas.py extraer 02-lico-upec-2026-004 LICO-UPEC-2026-004 $C --psql "$Q"
python3 scripts/genera_semillas.py extraer 03-re-cep-upec-2025-014 RE-CEP-UPEC-2025-014 $C --psql "$Q"
python3 scripts/genera_semillas.py generar
```

En el proyecto de Tulcán se corrigieron a mano el nombre y el segundo título que la antigua V004 traía mal («Cetro…» y
«ESTANCIA-ACADEMICA»). Una base ya cargada con estas semillas los conserva corregidos.

Solo lee, y repite byte a byte la misma salida. Se detiene si el proyecto tiene firmantes; `--sin-firmantes` los
omite.

## Parte 2. Marcar, ver y copiar

El [061](061-copiar-con-precios-vigentes-y-duplicar.md) cambió después dos cosas: la copia de un ejemplo toma los
precios vigentes y sí hay una ruta para duplicar un proyecto propio.

| Ruta (`/api/v1`) | Quién | Qué hace |
|---|---|---|
| `PUT /proyectos/{id}/disponible-para-copiar` `{disponible}` | SUPER_ADMIN, sobre proyectos suyos | Marca o retira; 200 con el proyecto. 403 a un usuario normal, 404 si es ajeno |
| `GET /proyectos-ejemplo` | cualquier sesión | Ficha de cada ejemplo, por nombre; sin dueño ni correo |
| `POST /proyectos-ejemplo/{id}/copias` `{nombre?}` | cualquier sesión | 201 con el proyecto nuevo. El cuerpo va siempre, aunque sea `{}` |

- La copia da el mismo 404 si el proyecto no existe, no está marcado, fue retirado o su dueño ya no es un
  SUPER_ADMIN activo. Vale también para un proyecto propio: solo se copia lo marcado.
- Copiar no abre el original: leerlo y editarlo sigue siendo solo de su dueño.
- `ProyectoResponse` añade `disponibleParaCopiar`. Esa columna la escribe solo su ruta, para que guardar los datos
  del proyecto a la vez no vuelva a marcarlo.

**La copia.** `CopiaDeProyecto` pasa parámetros, regla de redondeo, insumos y todas las versiones, cada una con
`CopiaDeVersion`. Son `INSERT … SELECT`: su número depende de las versiones y no de los APU. No recalcula ni
renumera, así que los importes son los del original.

| No se copia | Por qué |
|---|---|
| Firmantes | son personas |
| Marca, estado y plantilla de origen | la copia nace en borrador y sin marcar |
| Exportaciones | son del original |
| Fechas de creación | son las de la copia; la de cada precio sí pasa, porque copiarlo no lo revisa |

- El logo se copia: va dentro de la fila `proyecto`.
- Las notas de cada versión también viajan en la copia: quien marca un ejemplo debe revisarlas antes.
- Si el original usa un insumo que no es de su base (queda alguno de antes), en la copia se vuelve propio, con su
  precio.
- El original se bloquea compartido, primero el proyecto y luego sus versiones por id (plan 053): dos copias van a
  la vez, una edición espera y retirarlo mientras alguien espera da 404.
- `CopiaDeProyectoIT` falla si una tabla copiada gana una columna, o el proyecto una tabla, y nadie decide qué hacer.

Medido con 1,5 CPU: 0,8–0,9 s con 818 APU, 0,4–0,6 s con 298 y 0,2 s con dos versiones de 11; dos copias de la
grande a la vez, 1,5 s cada una.

## Parte 3. Plantillas en bloque

Aplicar una plantilla consultaba la base por cada fila y recalculaba APU por APU. Con 818 APU llegó a pasar de
60 s y dar error 500. Ahora sigue las reglas del [054](054-velocidad-con-proyectos-grandes.md):

- `ResolverInsumoPlantillaService.leerInsumos` lee de una vez los insumos del proyecto y los candidatos de las
  demás bases. Los APU se arman en memoria, con las reglas de identidad del plan 053.
- `AltaEnBloque` guarda con una sentencia por tabla. Las filas viajan como JSON y PostgreSQL las abre con
  `jsonb_to_recordset`. Una columna nueva que la plantilla deba llenar se añade ahí.
- Se recalcula una vez, al final. Lo usan la plantilla de proyecto y el lote de plantillas de APU.
- Guardar un proyecto como plantilla también lee en bloque.
- `GET /plantillas-proyecto` ya no trae `snapshotEstructura`; el detalle, `GET /plantillas-proyecto/{id}`, sí. La
  lista de plantillas de APU ya era ligera.

RE-CEP, 818 APU, Core con 1,5 CPU y prioridad mínima. Segundos y sentencias que recibe PostgreSQL:

| Operación | Antes | Después |
|---|---:|---:|
| Guardar como plantilla | 18,9 s · 4 840 | 2,1 s · 12 |
| Aplicar la plantilla | error 500 a los 60 s; otra vez, 17,8–23,1 s | 3,2 s la primera y 1,8 s la segunda · 855 |
| Lote de 20 plantillas de APU | 1,9–2,9 s · 2 040 | 1,2–1,6 s · 1 170 |
| Lista con esa plantilla | 966 958 bytes | 278 bytes |

Las sentencias que quedan son escrituras del recálculo, una por APU o rubro, en lotes de 50. El proyecto creado,
el lote, las advertencias y los eventos salieron iguales con el código anterior y el nuevo. En el contenido
guardado solo cambia cómo se escribe un porcentaje de herramienta menor: `0.0000` donde decía `0.000000`.

## Criterios de terminado

```bash
./gradlew :core:test --tests '*ejemplo*' --tests '*CopiaDeVersionIT' --tests '*SeedIT' \
  --tests 'ec.uce.propuestas.plantilla.*' --tests '*PlantillaLote*' --tests '*PlantillasEntreProyectosRealesIT' \
  --tests '*ComparacionPublicadosTest'
# BUILD SUCCESSFUL
```
