# 04 — Datos que se cargan aparte de las migraciones

- **Regla** ([`plans/059`](../plans/059-esquema-limpio-y-datos-aparte.md)): las migraciones crean el esquema y los datos
  mínimos de arranque. Cuentas, insumos, plantillas y proyectos se cargan con un script. `MigracionesSinDatosIT` lo
  comprueba.
- El plan original de V004 (tres escenarios, conteos y verificación de 2026-08-02) está en el historial de git, antes
  del plan 059.

| Datos | Dónde están | Cómo se cargan |
|---|---|---|
| 11 unidades, parámetros del sistema y 4 valores de referencia | `V002__referencia.sql` | Flyway, al arrancar Core |
| Tres cuentas de prueba | `scripts/cuentas-de-prueba.sql` | `scripts/cuentas-de-prueba.sh` |
| Base central y plantillas de APU | `semillas/00-catalogo-apu.sql` | `scripts/cargar-ejemplos.sh` |
| Tres proyectos de ejemplo | `semillas/01-…`, `02-…` y `03-…` | `scripts/cargar-ejemplos.sh` |

En una base nueva, con Core ya arrancado una vez para que existan las tablas:

```bash
scripts/cuentas-de-prueba.sh psql -h localhost -U <usuario> -d <base>
scripts/cargar-ejemplos.sh admin@uce.edu.ec psql -h localhost -U <usuario> -d <base>
```

Los dos aceptan cualquier orden que llegue a `psql` (local, `docker exec -i`, `kubectl exec -i`) y se pueden repetir: no
duplican nada ni pisan lo que alguien haya cambiado.

## 1. Cuentas de prueba

| Nombre | Correo | Contraseña | Rol |
|---|---|---|---|
| John Doe | john@uce.edu.ec | `User123123` | USUARIO |
| Ana de Armas | ana@gmail.com | `User123123` | USUARIO |
| Admin | admin@uce.edu.ec | `admin` | SUPER_ADMIN |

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

## 2. Catálogo de APU

`semillas/00-catalogo-apu.sql` trae la base central «Base IESS Cetro Médico Tulcán» (93 insumos: 11 de equipo, 16 de mano
de obra y 66 materiales) y 12 plantillas de APU del sistema, sin precios. No son de ninguna cuenta. Si en la base queda
algo de este catálogo, no se vuelve a cargar: un administrador pudo cambiarlo.

## 3. Proyectos de ejemplo

Quedan `FINALIZADO` y disponibles para copiar en la cuenta SUPER_ADMIN que se indique. Decisiones y forma de
regenerarlos en [`plans/055`](../plans/055-proyectos-de-ejemplo.md); origen de los datos en
[`plans/052`](../plans/052-proyectos-upec-precargados.md).

| Tabla | `CMT-2023` | `LICO-UPEC-2026-004` | `RE-CEP-UPEC-2025-014` |
|---|---|---|---|
| `presupuesto` | v1: 395115.3155 | v1 referencia, vigente: 603591.86; v2 oferta adjudicada: 567376.32 | v1: 3299999.905614 |
| `insumo` | 645 | 26 | 611 |
| `capitulo` | 33 | 1 por versión | 130 |
| `apu`, `rubro` y `actividad` | 298 de cada una | 11 de cada una por versión | 818 de cada una |
| `apu_seccion` / `apu_detalle` | 1192 / 2636 | 44 / 65 por versión | 3272 / 5672 |
| `cronograma` | 6 meses, revisado | 4 meses por versión, revisado | 12 meses, revisado |
| Regla de redondeo | fila, indirecto y precio a 2, `HALF_UP` | fila a 2, precio a 5, renglón a 2, `HALF_UP` | fila a 4; costo directo, indirecto y precio a 2; `HALF_EVEN` |

No llevan `firmante` ni `log_actividad`.
