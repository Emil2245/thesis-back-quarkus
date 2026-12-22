package ec.uce.propuestas.usuario.auth;

import ec.uce.propuestas.usuario.Rol;
import ec.uce.propuestas.usuario.UsuarioRepository;
import io.quarkus.security.ForbiddenException;
import io.quarkus.security.identity.SecurityIdentity;
import jakarta.annotation.Priority;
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
 * H-6.1 — en los recursos exclusivos de {@code SUPER_ADMIN} no basta el rol del token, que dura 60
 * minutos: la cuenta debe seguir activa y con ese rol en la base. Sin esto, un administrador dado de
 * baja podía reactivarse a sí mismo. Se decide por {@code @RolesAllowed} y no por la ruta para que
 * cubra también {@code PUT /proyectos/parametros-sistema} y los recursos que se añadan.
 */
@Provider
@Priority(Priorities.AUTHORIZATION)
public class AdministradorVigenteFilter implements ContainerRequestFilter {

    @Context
    ResourceInfo resourceInfo;

    @Inject
    SecurityIdentity identidad;

    @Inject
    UsuarioRepository usuarioRepo;

    @Override
    public void filter(ContainerRequestContext request) {
        if (!esSoloParaAdministradores()) return;
        if (!usuarioRepo.esAdministradorActivo(identidad.getPrincipal().getName())) {
            throw new ForbiddenException();
        }
    }

    private boolean esSoloParaAdministradores() {
        if (resourceInfo == null || resourceInfo.getResourceMethod() == null) return false;
        RolesAllowed roles = resourceInfo.getResourceMethod().getAnnotation(RolesAllowed.class);
        if (roles == null) roles = resourceInfo.getResourceClass().getAnnotation(RolesAllowed.class);
        return roles != null && Arrays.equals(roles.value(), new String[] {Rol.SUPER_ADMIN.name()});
    }
}
