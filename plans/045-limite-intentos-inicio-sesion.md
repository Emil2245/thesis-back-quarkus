# 045 — Límite de intentos de inicio de sesión

**Estado:** HECHO (2026-12-19). Implementado con la propuesta tal cual (5 fallos en 15 min bloquean
15 min, por correo, sin contador por IP): `LimiteIntentosService`, migración `V027`, configurable con
`AUTH_LOGIN_MAX_FALLOS`, `AUTH_LOGIN_VENTANA` y `AUTH_LOGIN_BLOQUEO`. Pruebas: `LimiteIntentosIT` (7).
Suite completa: 1098 pruebas, 0 fallos. Verificado en OpenShift con 2 réplicas de Core: 401 ×5 y luego
429 con `Retry-After`.
**Origen:** `thesis-docs/plan/architecture/10-recorte-y-microservicios-k3d-openshift.md` §17
(«Pendiente») y `11-plan-por-etapas-k3d.md` §3.2, que lo marcaba como «necesario antes de publicar».

## Contexto

La aplicación ya es pública en el OpenShift Developer Sandbox
(`https://propuestas-emil2245-dev.apps.rm1.0a51.p1.openshiftapps.com`). `POST /api/v1/auth/login`
(`core/.../usuario/auth/AuthResource.java:55`, `AuthService.login`, línea ~158) no limita los
intentos: cualquiera puede probar contraseñas sin freno contra una cuenta. Las cuentas sembradas
tienen claves aleatorias del Secret `core`, pero las que se registran solo exigen 8 caracteres con
letra y número.

Lo que ya existe y sirve de patrón: el reenvío del correo de verificación responde
`429 cooldown-activo` (`AuthService.java:143`). La respuesta de login ya es la misma para correo
inexistente y clave incorrecta (verificación ficticia contra `DUMMY_HASH`): eso no se toca.

**Restricción de despliegue:** Core corre con **2 a 4 réplicas** (HPA) detrás del router; un
contador en memoria por réplica no limita nada (cada intento puede caer en otra). El estado tiene
que estar en PostgreSQL.

## Propuesta (aplicada; el autor pidió implementarla el 2026-12-19)

- Contador **por correo normalizado**: tras **5 fallos en 15 min**, `429 demasiados-intentos` con
  `Retry-After` durante 15 min, **aunque la clave sea correcta**. Un login correcto antes del
  bloqueo pone el contador a cero.
- La respuesta del bloqueo es igual exista o no el correo (no revelar cuentas).
- Migración `V027__intentos_inicio_sesion.sql`: tabla `intento_inicio_sesion (email, fallos,
  primer_fallo, bloqueado_hasta)` con clave por email; actualizar con `INSERT … ON CONFLICT` para
  que dos réplicas no se pisen.
- Registrar el bloqueo en el log de actividad (`EventoLogActividad`) sin la clave.
- Opcional, decidir: contador adicional por IP (`X-Forwarded-For` que pone el router de OpenShift)
  para frenar el barrido de muchas cuentas.

## Alcance

- Dentro: `AuthService.login`, nueva entidad/repositorio, migración V027, `GlobalExceptionMapper`
  si hace falta el `Retry-After`, pruebas, `thesis-docs/plan/architecture/07-api-contract.md`
  (nuevo 429 en `/auth/login`) y `06-database-schema.md`.
- Fuera: el motor de cálculo, refresh/logout, captcha, el frontend (aparte: mostrar el mensaje
  del 429, que ya llega en `mensaje`).

## Criterios de terminado

```bash
./gradlew :core:test --tests '*Auth*'     # verde, con pruebas nuevas:
#  - 5 fallos -> el 6.º intento da 429 demasiados-intentos, también con la clave correcta
#  - tras la ventana, vuelve a aceptar
#  - correo inexistente: mismo 429 tras 5 fallos
#  - login correcto antes del límite reinicia el contador
# Contra el Sandbox (dos réplicas de Core), con un correo de prueba:
for i in $(seq 6); do curl -s -o /dev/null -w '%{http_code} ' -H 'Content-Type: application/json' \
  -d '{"email":"nadie@example.test","password":"x1x1x1x1"}' "$APP/api/v1/auth/login"; done
# esperado: 401 401 401 401 401 429
```

Salida de escape: si el autor prefiere otro umbral, ventana o el contador por IP, detenerse y
preguntar; no inventar la política.
