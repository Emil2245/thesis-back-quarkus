# Estado del piloto SUS

**Corte:** 2026-09-09 · **Estado dual:** DONE técnico / piloto SUS 1–2 pendiente.

- Implementación backend y cinco artefactos del piloto preparados; Plan 040 e I-11 técnico cerrados.
  (Nota 2026-12-19: hoy se conservan cuatro — 00, 02, 03 y 04; `01-cuestionario-brooke-es.md` se retiró en `da6fd21` y sigue en el historial git.)
- ☐ Piloto ejecutado con 1–2 participantes.
- ☐ Puntajes o tiempos registrados.

El piloto humano no se ejecutó porque no se proporcionó evidencia de participantes. El frontend existe en `../thesis-front-react`; no se declara ausente. Proponer una sesión futura cuando haya participantes disponibles y un entorno local operativo. Esta plantilla no fabrica resultados ni puntajes y no mezcla el piloto con la medición I-12 (n≥5).

Brecha operativa (cerrada; desde el plan 059, con `scripts/cuentas-de-prueba.sh`): la BD de prueba contiene John Doe y Ana de Armas como USUARIO más el SUPER_ADMIN `admin@uce.edu.ec` / `admin`. La colección admin usa `adminEmail`/`adminPassword` desde `environments/dev.bru` sin bootstrap manual.
