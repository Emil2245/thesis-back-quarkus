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
