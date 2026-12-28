package ec.uce.propuestas.proyecto.ejemplo;

import jakarta.validation.constraints.Size;

/**
 * @param nombre sin él, la copia lleva el del original
 * @param contenido sin él, {@link ContenidoCopia#TODO}
 */
public record CopiarProyectoRequest(@Size(max = 200) String nombre, ContenidoCopia contenido) {

    public CopiarProyectoRequest {
        if (contenido == null) contenido = ContenidoCopia.TODO;
    }
}
