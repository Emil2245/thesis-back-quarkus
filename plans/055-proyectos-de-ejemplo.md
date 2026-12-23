# 055 — Proyectos de ejemplo que cualquiera puede copiar

- **Estado:** en curso (2026-12-23), en la rama local `fix/redondeo-oficial`.
- **Origen:** etapa 6 de `thesis-docs/plan/roadmap/04-ejemplos-y-velocidad.md`.
- **Fuera de alcance:** pantallas, copiar proyectos no marcados (ni propios ni ajenos), motor y V001–V034.

## Parte 1. Los ejemplos salen de Flyway

Un proyecto no es esquema: como migración quedaría fijo para siempre, se cargaría en cada base de prueba y no se
podría omitir. V035 y V036 solo existían en esta rama, así que se retiran.

| Archivo de `semillas/` | Proyecto | Total |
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
- El Tulcán que V004 da a john se queda como está. No está marcado.

**Regenerarlos.** Hace falta si cambian el motor, una tabla copiada o la huella del presupuesto; lo avisa
`ProyectosUpecSeedIT`. Con una base donde estén cargados y ya recalculados:

```bash
Q="docker exec -i <contenedor> psql -U <usuario> -d <base>"; C="--cuenta admin@uce.edu.ec"
python3 scripts/genera_semilla_proyecto.py CMT-2023 1 $C --psql "$Q" > semillas/01-cmt-2023.sql
python3 scripts/genera_semilla_proyecto.py LICO-UPEC-2026-004 2 $C --psql "$Q" > semillas/02-lico-upec-2026-004.sql
python3 scripts/genera_semilla_proyecto.py RE-CEP-UPEC-2025-014 3 $C --psql "$Q" > semillas/03-re-cep-upec-2025-014.sql
```

Solo lee, y repite byte a byte la misma salida. Se detiene si el proyecto tiene firmantes; `--sin-firmantes` los
omite.

## Parte 2. Marcar, ver y copiar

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
- Si el original usa un insumo que no es de su base (queda alguno de antes), en la copia se vuelve propio, con su
  precio.
- El original se bloquea compartido, primero el proyecto y luego sus versiones por id (plan 053): dos copias van a
  la vez, una edición espera y retirarlo mientras alguien espera da 404.
- `CopiaDeProyectoIT` falla si una tabla copiada gana una columna, o el proyecto una tabla, y nadie decide qué hacer.

Medido con 1,5 CPU: 0,8–0,9 s con 818 APU, 0,4–0,6 s con 298 y 0,2 s con dos versiones de 11; dos copias de la
grande a la vez, 1,5 s cada una.
