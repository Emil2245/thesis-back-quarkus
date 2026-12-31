package ec.uce.propuestas.common;

import jakarta.validation.ConstraintViolationException;
import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.ext.ExceptionMapper;
import jakarta.ws.rs.ext.Provider;
import java.sql.SQLException;
import org.jboss.logging.Logger;

@Provider
public class GlobalExceptionMapper implements ExceptionMapper<Throwable> {

    private static final Logger LOG = Logger.getLogger(GlobalExceptionMapper.class);

    private static final String INTERBLOQUEO = "40P01";
    private static final String DUPLICADO = "23505";

    @Override
    public Response toResponse(Throwable t) {
        if (t instanceof WebApplicationException wae) {
            Response original = wae.getResponse();
            // If the entity is already an ErrorPayload, pass it through
            if (original.getEntity() instanceof ErrorPayload) {
                return original;
            }
            int status = original.getStatus();
            String codigo = codePorEstatus(status);
            String mensaje = mensajeLegible(wae, status, codigo);
            return Response.status(status)
                    .entity(new ErrorPayload(codigo, mensaje))
                    .build();
        }

        if (t instanceof ConstraintViolationException cve) {
            String firstMsg = cve.getConstraintViolations().stream()
                    .findFirst()
                    .map(v -> v.getMessage())
                    .orElse("Datos de entrada inválidos");
            return Response.status(400)
                    .entity(new ErrorPayload("validacion", firstMsg))
                    .build();
        }

        // Un importe calculado no cabe en su columna. La transacción ya se revirtió.
        if (esImporteQueNoCabe(t)) {
            return Response.status(400)
                    .entity(new ErrorPayload("validacion", LimitesNumericos.MENSAJE_IMPORTE))
                    .build();
        }

        // PostgreSQL no guarda el carácter nulo en un texto.
        if (tieneSqlState(t, "22021")) {
            return Response.status(400)
                    .entity(new ErrorPayload("validacion", "El texto tiene un carácter no permitido"))
                    .build();
        }

        // Interbloqueo: PostgreSQL canceló esta operación para que la otra terminara. No se guardó nada.
        // Unicidad: los servicios la comprueban antes de guardar, así que otra operación se adelantó.
        if (esOperacionSimultanea(t)) {
            if (tieneSqlState(t, DUPLICADO)) {
                LOG.warnf("Valor único ya guardado por otra operación: %s", restriccion(t));
            }
            return Response.status(409)
                    .entity(new ErrorPayload(
                            "operacion-simultanea",
                            "Otra operación estaba cambiando los mismos datos y no se guardó nada. Inténtalo de nuevo"))
                    .build();
        }

        // Fallthrough: 500 — log throwable, never leak internals
        LOG.error("Error inesperado del servidor", t);
        return Response.status(500)
                .entity(new ErrorPayload("servidor", "Error interno del servidor"))
                .build();
    }

    /** Quien convierte los fallos en un 400 debe dejar pasar este: los datos estaban bien. */
    public static boolean esOperacionSimultanea(Throwable t) {
        return tieneSqlState(t, INTERBLOQUEO) || tieneSqlState(t, DUPLICADO);
    }

    public static boolean esImporteQueNoCabe(Throwable t) {
        return tieneSqlState(t, "22003");
    }

    /** Solo el nombre: el mensaje de PostgreSQL incluye el valor repetido, que puede ser un correo. */
    private static String restriccion(Throwable t) {
        for (Throwable causa = t; causa != null; causa = causa.getCause()) {
            if (causa instanceof org.hibernate.exception.ConstraintViolationException c) return c.getConstraintName();
        }
        return "desconocida";
    }

    private static boolean tieneSqlState(Throwable t, String estado) {
        for (Throwable causa = t; causa != null; causa = causa.getCause()) {
            if (causa instanceof SQLException sql && estado.equals(sql.getSQLState())) return true;
        }
        return false;
    }

    private static String codePorEstatus(int status) {
        return switch (status) {
            case 400 -> "validacion";
            case 401 -> "credenciales-invalidas";
            case 403 -> "acceso-denegado";
            case 404 -> "no-encontrado";
            case 410 -> "token-invalido-o-expirado";
            case 429 -> "cooldown-activo";
            default -> "servidor";
        };
    }

    /**
     * Para excepciones del framework (p. ej. {@code NotFoundException} por un
     * path param ilegible, {@code BadRequestException} por JSON malformado) el
     * mensaje JAX-RS es genérico ("HTTP 404 Not Found"). Se reemplaza por uno
     * legible en lenguaje de dominio salvo que la excepción traiga ya contexto.
     */
    private static String mensajeLegible(WebApplicationException wae, int status, String codigo) {
        String mensaje = wae.getMessage();
        if (mensaje == null || mensaje.isBlank() || mensaje.startsWith("HTTP ") || mensaje.equals(codigo)) {
            return switch (status) {
                case 404 -> "Recurso no encontrado";
                case 400 -> "Solicitud inválida";
                case 401 -> "Credenciales inválidas";
                case 403 -> "Acceso denegado";
                case 410 -> "Token inválido o expirado";
                case 429 -> "Demasiadas solicitudes, intente más tarde";
                default -> "Error del servidor";
            };
        }
        return mensaje;
    }
}
