package ec.uce.propuestas.usuario.auth;

import ec.uce.propuestas.usuario.auth.dto.*;
import io.quarkus.vertx.http.Uncompressed;
import jakarta.annotation.security.PermitAll;
import jakarta.inject.Inject;
import jakarta.validation.Valid;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import java.time.Duration;
import org.eclipse.microprofile.config.inject.ConfigProperty;

/** Nada de aquí se comprime: comprimir una respuesta con tokens ayuda a adivinarlos (BREACH, plan 056). */
@Path("/auth")
@Consumes(MediaType.APPLICATION_JSON)
@Produces(MediaType.APPLICATION_JSON)
public class AuthResource {

    @Inject
    AuthService svc;

    @ConfigProperty(name = "app.auth.reenvio-cooldown")
    Duration esperaEntreCorreos;

    // POST /auth/registro
    @POST
    @Uncompressed
    @Path("/registro")
    @PermitAll
    public Response registro(@Valid RegistroRequest r) {
        return Response.status(201).entity(svc.registrar(r)).build();
    }

    // POST /auth/verificar-email
    @POST
    @Uncompressed
    @Path("/verificar-email")
    @PermitAll
    public Response verificarEmail(@Valid VerificarEmailRequest r) {
        svc.verificarEmail(r.token());
        return Response.noContent().build();
    }

    // POST /auth/reenviar-verificacion
    @POST
    @Uncompressed
    @Path("/reenviar-verificacion")
    @PermitAll
    public Response reenviarVerificacion(@Valid ReenviarVerificacionRequest r) {
        svc.reenviarVerificacion(r.email(), esperaEntreCorreos);
        return Response.accepted().build(); // siempre 202, también si aún no toca reenviar
    }

    // POST /auth/login
    @POST
    @Uncompressed
    @Path("/login")
    @PermitAll
    public Response login(@Valid LoginRequest r) {
        return Response.ok(svc.login(r)).build();
    }

    // POST /auth/refresh
    @POST
    @Uncompressed
    @Path("/refresh")
    @PermitAll
    public Response refresh(@Valid RefreshRequest r) {
        return Response.ok(svc.refresh(r.refreshToken())).build();
    }

    // POST /auth/logout — la credencial es el propio refresh token: debe poder
    // revocarse aunque el access token haya caducado.
    @POST
    @Uncompressed
    @Path("/logout")
    @PermitAll
    public Response logout(@Valid RefreshRequest r) {
        svc.logout(r.refreshToken());
        return Response.noContent().build();
    }

    // POST /auth/recuperar
    @POST
    @Uncompressed
    @Path("/recuperar")
    @PermitAll
    public Response recuperar(@Valid RecuperarPasswordRequest r) {
        svc.iniciarRecuperacion(r.email(), esperaEntreCorreos);
        return Response.accepted().build(); // always 202 — anti-enumeration
    }

    // POST /auth/restablecer
    @POST
    @Uncompressed
    @Path("/restablecer")
    @PermitAll
    public Response restablecer(@Valid RestablecerPasswordRequest r) {
        svc.restablecerPassword(r);
        return Response.noContent().build();
    }

    // POST /auth/aceptar-invitacion
    @POST
    @Uncompressed
    @Path("/aceptar-invitacion")
    @PermitAll
    public Response aceptarInvitacion(@Valid AceptarInvitacionRequest r) {
        svc.aceptarInvitacion(r);
        return Response.noContent().build();
    }
}
