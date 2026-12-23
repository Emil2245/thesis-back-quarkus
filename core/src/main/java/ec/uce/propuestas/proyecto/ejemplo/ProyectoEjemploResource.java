package ec.uce.propuestas.proyecto.ejemplo;

import ec.uce.propuestas.common.ProblemaException;
import ec.uce.propuestas.common.UuidV7;
import ec.uce.propuestas.proyecto.dto.ProyectoResponse;
import ec.uce.propuestas.usuario.UsuarioRepository;
import io.quarkus.security.identity.SecurityIdentity;
import jakarta.annotation.security.RolesAllowed;
import jakarta.inject.Inject;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import java.util.List;

/**
 * Plan 055 — proyectos de ejemplo. Cualquier usuario con sesión ve su ficha y se hace una copia; el original
 * solo lo abre su dueño, por las rutas de siempre.
 */
@Path("/proyectos-ejemplo")
@Produces(MediaType.APPLICATION_JSON)
@Consumes(MediaType.APPLICATION_JSON)
@RolesAllowed({"USUARIO", "SUPER_ADMIN"})
public class ProyectoEjemploResource {

    @Inject
    ProyectoEjemploService service;

    @Inject
    SecurityIdentity identity;

    @Inject
    UsuarioRepository usuarioRepository;

    @GET
    @Consumes(MediaType.WILDCARD)
    public List<ProyectoEjemploResponse> listar() {
        return service.listar();
    }

    @POST
    @Path("/{proyectoId}/copias")
    public Response copiar(@PathParam("proyectoId") String proyectoId, @NotNull @Valid CopiarEjemploRequest req) {
        ProyectoResponse copia = service.copiar(UuidV7.parse(proyectoId), usuarioId(), req.nombre());
        return Response.status(Response.Status.CREATED).entity(copia).build();
    }

    private Long usuarioId() {
        return usuarioRepository
                .findByEmail(identity.getPrincipal().getName())
                .map(u -> u.id)
                .orElseThrow(() -> ProblemaException.noEncontrado("Usuario autenticado no encontrado"));
    }
}
