package ec.uce.propuestas.common.config;

import ec.uce.propuestas.motor.PerfilRedondeo;
import jakarta.annotation.security.PermitAll;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import java.util.List;
import java.util.stream.Stream;

/** Endpoint público {@code GET /api/v1/config/perfiles-redondeo}: catálogo fijo, en orden de menú. */
@Path("/config/perfiles-redondeo")
@Produces(MediaType.APPLICATION_JSON)
public class PerfilRedondeoResource {

    @GET
    @PermitAll
    public List<PerfilRedondeoResponse> listar() {
        return Stream.of(PerfilRedondeo.values())
                .map(PerfilRedondeoResponse::from)
                .toList();
    }
}
