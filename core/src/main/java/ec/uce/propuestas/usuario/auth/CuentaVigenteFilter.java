package ec.uce.propuestas.usuario.auth;

import ec.uce.propuestas.common.ProblemaException;
import ec.uce.propuestas.usuario.Rol;
import ec.uce.propuestas.usuario.UsuarioRepository;
import io.quarkus.security.ForbiddenException;
import io.quarkus.security.UnauthorizedException;
import io.quarkus.security.identity.SecurityIdentity;
import jakarta.annotation.Priority;
import jakarta.annotation.security.PermitAll;
import jakarta.annotation.security.RolesAllowed;
import jakarta.inject.Inject;
import jakarta.ws.rs.Priorities;
import jakarta.ws.rs.container.ContainerRequestContext;
import jakarta.ws.rs.container.ContainerRequestFilter;
import jakarta.ws.rs.container.ResourceInfo;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.ext.Provider;
import java.util.Arrays;

/**
 * El token dura 60 minutos, así que en cada petición con sesión se comprueba en la base que la cuenta existe y sigue
 * activa: 401 si ya no existe o cambió de correo y 403 {@code cuenta-desactivada} si se dio de baja. En los recursos
 * exclusivos de {@code SUPER_ADMIN} debe tener además ese rol ahora mismo (H-6.1). Se decide por
 * {@code @RolesAllowed} y no por la ruta para que cubra los recursos que se añadan; los {@code @PermitAll} no se
 * tocan, aunque la petición traiga un token.
 */
@Provider
@Priority(Priorities.AUTHORIZATION)
public class CuentaVigenteFilter implements ContainerRequestFilter {

    @Context
    ResourceInfo resourceInfo;

    @Inject
    SecurityIdentity identidad;

    @Inject
    UsuarioRepository usuarioRepo;

    @Override
    public void filter(ContainerRequestContext request) {
        RolesAllowed roles = rolesDelRecurso();
        if (roles == null) return;
        var cuenta =
                usuarioRepo.buscarAcceso(identidad.getPrincipal().getName()).orElseThrow(UnauthorizedException::new);
        if (!cuenta.activo()) throw cuentaDesactivada();
        boolean soloAdministradores = Arrays.equals(roles.value(), new String[] {Rol.SUPER_ADMIN.name()});
        if (soloAdministradores && cuenta.rol() != Rol.SUPER_ADMIN) throw new ForbiddenException();
    }

    private static ProblemaException cuentaDesactivada() {
        return new ProblemaException(403, "cuenta-desactivada", "La cuenta está desactivada");
    }

    private RolesAllowed rolesDelRecurso() {
        if (resourceInfo == null || resourceInfo.getResourceMethod() == null) return null;
        RolesAllowed delMetodo = resourceInfo.getResourceMethod().getAnnotation(RolesAllowed.class);
        if (delMetodo != null || resourceInfo.getResourceMethod().isAnnotationPresent(PermitAll.class)) {
            return delMetodo;
        }
        return resourceInfo.getResourceClass().getAnnotation(RolesAllowed.class);
    }
}
