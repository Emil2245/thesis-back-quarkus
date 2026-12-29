# Plan 064: cambiar el estado del proyecto

- **Fecha:** 2026-12-29. **Estado:** hecho en la rama local `feat/datos-y-copias`, con su pantalla en la SPA.
- **Origen:** decisión de Kevin: el usuario cambia el estado a mano. Hasta ahora todos quedaban en Borrador.
- **Fuera de alcance:** el motor, las migraciones y cualquier cambio automático del estado.

## Qué se decidió

- El estado (`BORRADOR`, `EN_PROCESO`, `FINALIZADO`) es una etiqueta para organizarse. Se pasa de cualquiera a cualquiera.
- No bloquea editar, copiar ni exportar, y no cambia importes, fechas de precios ni el cronograma.
- Un finalizado no se elimina: 400 `validacion`, y el mensaje dice que se cambie el estado.
- Un proyecto nuevo y toda copia nacen en Borrador. Un ejemplo finalizado se sigue copiando.
- Solo lo cambia el dueño. Si es ajeno o no existe, 404.

## Contrato

- `PUT /proyectos/{id}` admite `estado`. Si falta, no se toca. `null` u otro valor: 400 `validacion`, «El estado debe ser
  BORRADOR, EN_PROCESO o FINALIZADO».
- `GET /proyectos`: con `q` o `estado`, `total` y `totalPaginas` cuentan solo lo filtrado. Antes contaban todos.
- Toda lista paginada responde 400 `validacion` si `page` es negativa (`PaginaFueraDeRangoFilter`). Antes, 500 en las de
  proyectos, APU e insumos.

## Criterios de terminado

`./gradlew :core:test` → BUILD SUCCESSFUL. Pruebas: `ProyectoResourceIT`, `ProyectoEjemploResourceIT` y `ErrorContractIT`.
