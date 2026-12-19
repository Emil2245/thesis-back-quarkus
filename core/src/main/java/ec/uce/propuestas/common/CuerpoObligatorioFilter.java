package ec.uce.propuestas.common;

import jakarta.validation.Valid;
import jakarta.ws.rs.container.ContainerRequestContext;
import jakarta.ws.rs.container.ContainerRequestFilter;
import jakarta.ws.rs.container.ResourceInfo;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.ext.Provider;
import java.lang.reflect.Parameter;
import java.util.Arrays;

/**
 * Una petición sin cuerpo a un recurso que recibe un DTO obligatorio ({@code @Valid}) responde 400
 * {@code validacion}. Sin este filtro el DTO llega {@code null} y el recurso falla con 500.
 * Los cuerpos opcionales (p. ej. duplicar un APU) no llevan {@code @Valid} y no se tocan.
 */
@Provider
public class CuerpoObligatorioFilter implements ContainerRequestFilter {

    static final String MENSAJE = "El cuerpo de la petición debe ser un objeto JSON";

    @Context
    ResourceInfo resourceInfo;

    @Override
    public void filter(ContainerRequestContext request) {
        if (tieneCuerpo(request) || resourceInfo == null || resourceInfo.getResourceMethod() == null) return;
        if (Arrays.stream(resourceInfo.getResourceMethod().getParameters())
                .anyMatch(CuerpoObligatorioFilter::esDtoObligatorio)) {
            throw ProblemaException.validacion(MENSAJE);
        }
    }

    /** Sin Content-Length positivo ni Transfer-Encoding no hay cuerpo (RFC 9112 §6.3). */
    private static boolean tieneCuerpo(ContainerRequestContext request) {
        return request.getLength() > 0
                || (request.getLength() < 0 && request.getHeaderString("Transfer-Encoding") != null);
    }

    /** El cuerpo es el único parámetro anotado solo con {@code @Valid}; los demás llevan {@code @PathParam}, etc. */
    private static boolean esDtoObligatorio(Parameter p) {
        return p.isAnnotationPresent(Valid.class) && p.getAnnotations().length == 1;
    }
}
