# 04 — Datos que se cargan aparte de las migraciones

- **Regla** ([`plans/059`](../plans/059-esquema-limpio-y-datos-aparte.md)): las migraciones crean el esquema y los datos
  mínimos de arranque. Cuentas, insumos, plantillas y proyectos se cargan con un script. `MigracionesSinDatosIT` lo
  comprueba.
- El plan original de V004 (tres escenarios, conteos y verificación de 2026-08-02) está en el historial de git, antes
  del plan 059.

| Datos | Dónde están | Cómo se cargan |
|---|---|---|
| 29 unidades, parámetros del sistema y 4 valores de referencia | `V002__referencia.sql` | Flyway, al arrancar Core |
| Tres cuentas de prueba | `scripts/cuentas-de-prueba.sql` | `scripts/cuentas-de-prueba.sh` |
| Tres bases centrales y 694 plantillas de APU | `semillas/catalogo/` | `scripts/cargar-catalogo.sh` |
| Tres proyectos de ejemplo | `semillas/ejemplos/` | `scripts/cargar-ejemplos.sh`, después del catálogo |

En una base nueva, con Core ya arrancado una vez para que existan las tablas:

```bash
scripts/cuentas-de-prueba.sh psql -h localhost -U <usuario> -d <base>
scripts/cargar-catalogo.sh psql -h localhost -U <usuario> -d <base>
scripts/cargar-ejemplos.sh admin@uce.edu.ec psql -h localhost -U <usuario> -d <base>
```

Los tres aceptan cualquier orden que llegue a `psql` (local, `docker exec -i`, `kubectl exec -i`) y se pueden repetir: no
duplican nada ni pisan lo que alguien haya cambiado.

Los SQL de `semillas/` se generan con `python3 scripts/genera_semillas.py generar` a partir de `semillas/datos/`. No se
editan a mano ([`plans/060`](../plans/060-bases-centrales-y-ejemplos-enlazados.md)).

## 1. Cuentas de prueba

| Nombre | Correo | Contraseña | Rol |
|---|---|---|---|
| John Doe | john@uce.edu.ec | `User123123` | USUARIO |
| Ana de Armas | ana@gmail.com | `User123123` | USUARIO |
| Admin | admin@uce.edu.ec | `admin` | SUPER_ADMIN |

Para crear solo al administrador, sin John ni Ana: `scripts/cuentas-de-prueba.sh --solo-admin psql …`. Si ya existían,
siguen igual.

Las contraseñas son públicas. Para dar otra al administrador, use `SEED_ADMIN_PASSWORD`:

- **al crear la cuenta:** `SEED_ADMIN_PASSWORD=… scripts/cuentas-de-prueba.sh psql …`. El usuario de `psql` necesita
  permiso `CREATE` en la base, porque la cifra `pgcrypto`. Si el servidor tiene `log_statement=all`, PostgreSQL escribe
  esa contraseña en su registro: en ese caso use la otra vía;
- **en Core:** con la variable definida, al arrancar cambia la contraseña pública por esa y cierra las sesiones. Una
  contraseña propia no se toca, y una cuenta dada de baja sigue de baja.

**En producción** (perfil `prod`), John y Ana pueden usar la suya, pero ningún SUPER_ADMIN entra ni renueva la sesión con
una de estas contraseñas: recibe 403 `clave-publica`, sea cual sea su correo. La cuenta no cambia. Para entrar, restablezca
la contraseña con el enlace de recuperación o, si es admin@uce.edu.ec, defina `SEED_ADMIN_PASSWORD` y reinicie Core.

El script falla y no crea nada si al final admin@uce.edu.ec no es un SUPER_ADMIN activo y verificado; por ejemplo, porque
alguien se registró antes con ese correo.

Las contraseñas están en `CuentasSembradas.java` y sus hashes, bcrypt `$2a$10$`, en `scripts/cuentas-de-prueba.sql`. Si se
cambian, hay que cambiar los dos; `CuentasSembradasIT` falla si no corresponden.

## 2. Catálogo

Una base central por documento publicado. Los precios llevan la fecha de publicación del proceso.

| Base central | Insumos | Fecha del precio |
|---|---|---|
| Centro Médico Tulcán (COTO-CSB-TU-2025-001, IESS) | 621 | 2025-05-15 |
| Cubiertas UPEC (LICO-UPEC-2026-004) | 25 | 2026-10-20 |
| Estancia académica UPEC (RE-CEP-UPEC-2025-014) | 607 | 2025-11-25 |

No se unen en una sola: 17 insumos aparecen en más de una con precios distintos, y los totales publicados cambiarían.

Las 694 plantillas de APU son los APU distintos de esos documentos: 292, 11 y 391. No llevan precios: cada línea nombra su
insumo central. Quedan fuera 26 de la estancia, con su motivo en `semillas/datos/fuentes.json`
([`plans/062`](../plans/062-biblioteca-de-apu.md)).

La escritura de las bases centrales y de las plantillas está corregida (`semillas/datos/ortografia.csv`); la de los
ejemplos es la del documento publicado.

Nada de esto es de una cuenta. Una base que ya está no se toca, y lo que un administrador borró desde la aplicación no se
repone: se sabe por la bitácora (`log_actividad`).

## 3. Proyectos de ejemplo

Quedan `FINALIZADO` y disponibles para copiar en la cuenta SUPER_ADMIN que se indique. Decisiones y forma de
regenerarlos en [`plans/055`](../plans/055-proyectos-de-ejemplo.md); origen de los datos en
[`plans/052`](../plans/052-proyectos-upec-precargados.md).

| Tabla | `CMT-2023` | `LICO-UPEC-2026-004` | `RE-CEP-UPEC-2025-014` |
|---|---|---|---|
| `presupuesto` | v1: 395115.3155 | v1 referencia, vigente: 603591.86; v2 oferta adjudicada: 567376.32 | v1: 3299999.905614 |
| `insumo` / enlazados con su base central | 621 / 621 | 26 / 25 | 611 / 607 |
| `capitulo` | 33 | 1 por versión | 130 |
| `apu`, `rubro` y `actividad` | 298 de cada una | 11 de cada una por versión | 818 de cada una |
| `apu_seccion` / `apu_detalle` | 1192 / 2636 | 44 / 65 por versión | 3272 / 5672 |
| `cronograma` | 6 meses, revisado | 4 meses por versión, revisado | 12 meses, revisado |
| Regla de redondeo | fila, indirecto y precio a 2, `HALF_UP` | fila a 2, precio a 5, renglón a 2, `HALF_UP` | fila a 4; costo directo, indirecto y precio a 2; `HALF_EVEN` |

No llevan `firmante` ni `log_actividad`. Sin enlace quedan los cinco que no son insumos publicados: una herramienta menor
escrita como equipo (`EQ-0005`) y cuatro montos deducidos para cuadrar una ficha (`MAT-0329`, `0483`, `0484` y `0485`).
