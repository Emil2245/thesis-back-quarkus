package ec.uce.propuestas.common;

import jakarta.ws.rs.container.ContainerRequestContext;
import jakarta.ws.rs.container.ContainerRequestFilter;
import jakarta.ws.rs.core.MultivaluedMap;
import jakarta.ws.rs.ext.Provider;

/**
 * Hibernate cuenta en un {@code int} las filas que se salta, {@code page * size}. Si no caben, el número sale negativo
 * y toda lista paginada fallaba con 500, igual que con una página negativa: aquí responde 400 {@code validacion}.
 */
@Provider
public class PaginaFueraDeRangoFilter implements ContainerRequestFilter {

    /** El mayor de los tamaños por defecto y máximos de las listas. */
    private static final int SIZE_SIN_INDICAR = 200;

    @Override
    public void filter(ContainerRequestContext request) {
        MultivaluedMap<String, String> query = request.getUriInfo().getQueryParameters();
        try {
            long page = Long.parseLong(query.getFirst("page"));
            if (page < 0) throw ProblemaException.validacion("El parámetro page no puede ser negativo");
            String size = query.getFirst("size");
            Math.toIntExact(Math.multiplyExact(page, size == null ? SIZE_SIN_INDICAR : Long.parseLong(size)));
        } catch (NumberFormatException e) {
            // Sin página, o no es un número: lo resuelve cada ruta.
        } catch (ArithmeticException e) {
            throw ProblemaException.validacion("page es demasiado grande");
        }
    }
}
