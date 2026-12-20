# Separación Core + Documentos

**Estado: etapas 01–05 cerradas; desplegado y probado en k3d (E0–E7, 2026-12-18) y en OpenShift Developer Sandbox (2026-12-19).** Los planes por etapa se retiraron del repositorio una vez ejecutados; el historial git conserva su detalle. El contrato vigente vive en `thesis-docs/plan/architecture/07-api-contract.md` y el diseño de módulos en `08-codebase-design.md`.

Son **dos servicios Quarkus en un build Gradle multiproyecto** (`core`, `documentos`, más `documentos-contract`), no dos repositorios. Core conserva PostgreSQL, Flyway, las reglas de negocio y la autorización; Documentos recibe proyecciones inmutables, renderiza y guarda el archivo en un bucket privado S3, sin acceso a la base.

## Decisiones tomadas

- Dos servicios y una sola base PostgreSQL; Core es el único dueño de tablas, migraciones y autorización del usuario.
- Descarga: `POST /documentos/{documento}/{id}/exportaciones` (idempotente con `Idempotency-Key`) captura datos en Core, Documentos renderiza y sube a S3, y Core entrega un ticket de un solo uso de **5 minutos** que transmite el objeto privado por proxy. Core entrega el objeto durante **24 horas**.
- Los GET de bytes y los *writers* de Core se retiraron en la etapa 05; ya no existen.
- Traefik enruta en k3d y las Routes de OpenShift en el Sandbox; Kubernetes ofrece descubrimiento y réplicas. No se agrega Consul.
- El borrado físico lo hace una regla de vencimiento del almacenamiento (RustFS: 1 día, prefijo `exports/`), que se configura en `thesis-deploy`; ocurre después de las 24 horas. La limpieza propia de Core se retiró (2026-12-17).
- No hay bucket de respaldo: los respaldos de PostgreSQL a S3 se retiraron (2026-12-17).
- Si el contrato vigente contradice una propuesta de estos planes, detenerse y acordar la actualización en `thesis-docs`.

## Sigue pendiente

1. Textos de la tesis que aún citan los GET retirados (se tratan como registro de lo evaluado).
2. ~~Verificaciones no ejecutadas: k6, Bruno y Playwright en vivo.~~ **Hecho (2026-12-18, etapas E4 y E5 en k3d):** `thesis-deploy` `tests/load/exportaciones.js` (k6 con clave de idempotencia y ticket), `tests/bruno.sh` (179 de 200; los 21 fallos son pruebas antiguas clasificadas) y el recorrido Playwright `pnpm e2e:k3d` del frontend.
3. ~~DOCX de especificaciones técnicas sin prueba con un APU que tenga ET.~~ **Hecho (2026-12-18, E4):** `thesis-deploy` `tests/e2e-export.sh` crea la ET por API y comprueba el contenido del DOCX.
4. GM-19 y GM-20: residuales aceptados (Plan 014), sin diagnóstico de causa.
5. Hecho en k3d (2026-12-18): regla de vencimiento de RustFS (E2), varias réplicas y fallos parciales (E4, `tests/fallos-parciales.sh`), escalado, caídas y actualizaciones (E5). Hecho en OpenShift Developer Sandbox (2026-12-19): tres Routes con TLS *edge* sobre un host (`/`, `/api`, `/q`) (AWS y producción quedaron fuera del alcance).
