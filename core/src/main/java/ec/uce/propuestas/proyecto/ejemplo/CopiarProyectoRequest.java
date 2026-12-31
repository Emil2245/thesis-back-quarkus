package ec.uce.propuestas.proyecto.ejemplo;

import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * @param nombre sin él, la copia lleva el del original
 * @param contenido un {@link ContenidoCopia}; sin él, {@code TODO}. Es un texto para que otro valor dé el error
 *                  {@code validacion}, que Jackson no da con un enumerado
 */
public record CopiarProyectoRequest(
        @Size(max = 200) String nombre,

        @Pattern(regexp = "TODO|ESTRUCTURA", message = "El contenido debe ser TODO o ESTRUCTURA")
        String contenido) {

    ContenidoCopia queCopiar() {
        return contenido == null ? ContenidoCopia.TODO : ContenidoCopia.valueOf(contenido);
    }
}
