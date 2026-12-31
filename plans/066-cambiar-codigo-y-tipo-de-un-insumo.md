# Plan 066: cambiar el código y el tipo de un insumo

- **Fecha:** 2026-12-30. **Estado:** hecho y revisado; unido a la rama local `feat/datos-y-copias`.
- **Origen:** al editar, el código y el tipo estaban fijos. Un código mal escrito obligaba a crear otro insumo y a
  cambiarlo en cada APU.
- **Fuera de alcance:** el motor, las migraciones, reemplazar un insumo por otro en varios APU y el módulo `documentos`.

## Regla

- **Código:** se puede cambiar siempre, también en uso. No interviene en el cálculo ni identifica al insumo
  (`IdentidadInsumo` compara tipo, descripción y unidad). Es único en su base, con el mismo error que al crear.
  Al crear y al editar se guarda sin espacios alrededor, como lo lee un CSV; si no, el CSV no lo encontraría.
- **Tipo:** se puede cambiar solo si ningún APU de ninguna versión usa el insumo. Decide la fórmula de la fila, su bloque
  y la base de la herramienta menor. Tampoco cambia el de una base central si lo usa una plantilla de cualquiera, ni el de
  una base personal si lo usa una plantilla de su dueño o de la biblioteca: con otro tipo, la fila quedaría pendiente al
  aplicarla.
- **Qué plantilla usa un insumo** lo decide el mismo código que la aplica (`ResolverInsumoPlantillaService`): la que lo
  nombra por su identificador y la que lo tomaría hoy para un proyecto que aún no lo tiene. Si el central que nombra se
  borró o su base está archivada, es el que coincide por código y texto. Uno igual en otra base no cuenta mientras el
  nombrado se pueda usar (plan 062).
- Al pasar a mano de obra o equipo la unidad queda en `h`. Al pasar a material o transporte hay que enviarla.
- `updated_at` sigue siendo la fecha del precio. El evento `insumo.editado` no cambia y no lleva el código.

## Contrato

`PUT /proyectos/{id}/insumos/{insumoId}`, `PUT /bases-personales/{id}/insumos/{insumoId}` y
`PUT /admin/bases-centrales/{id}/insumos/{insumoId}` admiten además `codigo` y `tipo`, opcionales. Si faltan o son nulos,
no cambian.

- 400 `validacion`: código vacío, de más de 50 caracteres o «Código duplicado en esta base»; «Unidad requerida».
- 409 `insumo-en-uso`: el tipo cambia y el insumo se usa. El mensaje dice en cuántos APU o plantillas y qué hacer.

## Decisiones

- **Importar un CSV** no manda ninguno de los dos. Busca por código: con el anterior crea otro insumo y con el nuevo
  actualiza.
- **Enlace con la base central.** Cambiar el código lo conserva, en el proyecto y en la central. Cambiar el tipo lo quita,
  como ya pasaba con la unidad: es otro insumo.
- **Insumo de un proyecto nombrado por una plantilla:** no impide el cambio. La plantilla no lo nombra a él, sino al
  central del que vino o a su texto; al aplicarla se copia del central o la fila queda pendiente, con aviso.
- **A la vez.** Quien agrega una fila y quien edita el insumo bloquean antes el proyecto (plan 053), y el uso se cuenta con
  el bloqueo puesto. No hay una fila con un insumo de otro tipo que su sección. Una base central o personal no tiene
  proyecto: por eso se bloquea además la fila del insumo (`for no key update`), siempre después de los proyectos y antes
  de los presupuestos, y se lee ya bloqueada. Sin eso, una petición guardaba su unidad con el tipo que puso la otra: un 500
  por el `CHECK` de la `h`, o un transporte en `h`. No choca con las copias en curso (`for key share`), no añade ninguna
  consulta y la importación solo bloquea las filas que ya iba a cambiar.
- **Límite conocido:** una plantilla personal hecha con un insumo sin enlace central lo busca en las demás bases por su
  código. Si se cambia en la base personal, otro proyecto que aún no lo tenga recibe la fila pendiente, con aviso. Ya pasaba
  al cambiar la descripción o la unidad.

## Criterios de terminado

`./gradlew :core:test --tests 'ec.uce.propuestas.{insumo,apu,plantilla,proyecto,recalculo}.*'` → BUILD SUCCESSFUL.
Pruebas nuevas: `CambiarCodigoYTipoIT` y cinco casos de `InsumoEnlazadoIT`.
