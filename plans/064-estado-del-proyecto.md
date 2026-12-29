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
- `PUT` y `DELETE` bloquean el proyecto al leerlo, como recálculo, importación y copias. Dos ediciones a la vez se
  aplican una sobre otra. Si una finaliza y otra elimina, manda la primera: 400 al eliminar o 404 al editar.
- `GET /proyectos`: con `q` o `estado`, `total` y `totalPaginas` cuentan solo lo filtrado. Antes contaban todos.
- Toda lista paginada responde 400 `validacion`, y el mensaje nombra el parámetro, si `page` es negativa, `size` es
  menor que 1 o alguno no es un entero de 32 bits (`PaginaFueraDeRangoFilter`). Antes, 500 o 404 según la ruta. Las de
  administración conservan `tamano-pagina-invalido` para un `size` fuera de rango.

## Criterios de terminado

`./gradlew :core:test` → BUILD SUCCESSFUL. Pruebas: `ProyectoResourceIT`, `ProyectoEjemploResourceIT` y `ErrorContractIT`.
