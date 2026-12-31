# Plan 058: leer un insumo del proyecto

- **Fecha:** 2026-12-26. **Estado:** hecho en la rama local `fix/redondeo-oficial`.
- **Origen:** el workspace permite editar un insumo desde el APU que lo usa. La fila del APU trae el `insumoId`, pero no
  el código ni el precio de la base, y si su precio es manual tampoco sirve para rellenar el formulario.
- **Fuera de alcance:** el motor, las reglas de edición y las migraciones.

## Cambio

`GET /api/v1/proyectos/{proyectoId}/insumos/{insumoId}` devuelve el mismo `InsumoResponse` que el listado. Responde 404
si el insumo es de otra base o el proyecto es de otra persona, y 400 si el identificador no es un UUIDv7.

Los APU que cambian al editar se siguen leyendo de `GET …/{insumoId}/usos`, que ya cuenta todas las versiones.

## Pruebas

`InsumoResourceIT.obtener_un_insumo_lo_devuelve_y_no_expone_los_de_otro_proyecto` y Bruno `TC-07-03b`.
