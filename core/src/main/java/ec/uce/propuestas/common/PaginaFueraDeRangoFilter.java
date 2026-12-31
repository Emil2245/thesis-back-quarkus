package ec.uce.propuestas.common;

import jakarta.ws.rs.container.ContainerRequestContext;
import jakarta.ws.rs.container.ContainerRequestFilter;
import jakarta.ws.rs.core.MultivaluedMap;
import jakarta.ws.rs.ext.Provider;

/**
 * Toda lista paginada responde 400 {@code validacion} si {@code page} o {@code size} no son enteros, son menores de lo
 * que se puede pedir o se saltan más filas, {@code page * size}, de las que Hibernate cuenta en un {@code int}. Sin
 * esto daban 404 o 500 según la ruta.
 */
@Provider
public class PaginaFueraDeRangoFilter implements ContainerRequestFilter {

    /** El mayor de los tamaños por defecto y máximos de las listas. */
    private static final int SIZE_SIN_INDICAR = 200;

    @Override
    public void filter(ContainerRequestContext request) {
        MultivaluedMap<String, String> query = request.getUriInfo().getQueryParameters();
        int page = entero(query, "page", 0);
        int size = entero(query, "size", SIZE_SIN_INDICAR);
        if (page < 0) throw ProblemaException.validacion("El parámetro page no puede ser negativo");
        // Las listas de administración ya lo rechazan, con su propio código: tamano-pagina-invalido.
        boolean deAdministracion = request.getUriInfo().getPath().startsWith("/admin/");
        if (size < 1 && !deAdministracion) throw ProblemaException.validacion("El parámetro size debe ser mayor que 0");
        if ((long) page * size > Integer.MAX_VALUE) throw ProblemaException.validacion("page es demasiado grande");
    }

    private static int entero(MultivaluedMap<String, String> query, String parametro, int sinIndicar) {
        String valor = query.getFirst(parametro);
        if (valor == null || valor.isEmpty()) return sinIndicar;
        try {
            return Integer.parseInt(valor);
        } catch (NumberFormatException e) {
            throw ProblemaException.validacion(
                    "El parámetro " + parametro + " debe ser un número entero, como máximo " + Integer.MAX_VALUE);
        }
    }
}
