package ec.uce.propuestas.usuario.auth;

import ec.uce.propuestas.common.ErrorPayload;
import ec.uce.propuestas.common.ProblemaException;
import ec.uce.propuestas.usuario.Rol;
import ec.uce.propuestas.usuario.TipoToken;
import ec.uce.propuestas.usuario.TokenUsuario;
import ec.uce.propuestas.usuario.Usuario;
import ec.uce.propuestas.usuario.UsuarioRepository;
import ec.uce.propuestas.usuario.audit.EventoLogActividad;
import ec.uce.propuestas.usuario.audit.service.LogActividadService;
import ec.uce.propuestas.usuario.auth.dto.*;
import ec.uce.propuestas.usuario.auth.mail.EnviadorCorreo;
import io.quarkus.runtime.configuration.ConfigUtils;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.persistence.LockModeType;
import jakarta.transaction.Transactional;
import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.core.Response;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Set;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.hibernate.exception.ConstraintViolationException;
import org.jboss.logging.Logger;

@ApplicationScoped
public class AuthService {

    private static final Logger LOG = Logger.getLogger(AuthService.class);

    // Canned dummy hash used for constant-time defence when email is unknown
    private static final String DUMMY_HASH = "$2a$10$wJ7c.T3JB0kV5iZz8Q1wnOgSbYbHHcFd3KaJq8XtsMgRm5Y9GNMhO";

    @Inject
    UsuarioRepository usuarioRepo;

    @Inject
    PasswordService passwordService;

    @Inject
    TokenService tokenService;

    @Inject
    EnviadorCorreo enviadorCorreo;

    @Inject
    LogActividadService logActividadService;

    @Inject
    LimiteIntentosService limiteIntentos;

    @Inject
    CuentasSembradas cuentasSembradas;

    boolean prod = ConfigUtils.isProfileActive("prod");

    @ConfigProperty(name = "app.privacidad.version", defaultValue = "2026-10")
    String politicaVersion;

    // -----------------------------------------------------------------------
    // Registration / verification
    // -----------------------------------------------------------------------

    @Transactional
    public UsuarioResponse registrar(RegistroRequest req) {
        if (!req.password().equals(req.passwordConfirmacion())) {
            throw error(400, "validacion", "Las contraseñas no coinciden");
        }
        if (!PasswordPolicy.isValid(req.password())) {
            throw error(400, "validacion", "La contraseña debe tener al menos 8 caracteres, una letra y un número");
        }
        if (usuarioRepo.isEmailTaken(req.email())) {
            throw error(400, "validacion", "El correo ya está registrado");
        }

        Usuario u = new Usuario();
        u.nombre = req.nombre();
        u.email = UsuarioRepository.normalizarEmail(req.email());
        u.passwordHash = passwordService.hash(req.password());
        registrarConsentimiento(u);
        usuarioRepo.persist(u);
        usuarioRepo.flush();

        Instant expiresAt = Instant.now().plus(tokenService.verificacionTtl());
        String raw = tokenService.issueOneTimeToken(
                u, TipoToken.VERIFICACION_EMAIL, tokenService.verificacionTtl(), u.email);
        enviadorCorreo.enviarVerificacion(u.email, raw, expiresAt);
        LOG.infof("Registro: usuario id=%d, email enviado", u.id);
        logActividadService.emitir(
                u.id, EventoLogActividad.AUTH_REGISTRO, "auth", null, Map.of("usuarioId", u.publicId));

        return toUsuarioResponse(u);
    }

    private void registrarConsentimiento(Usuario u) {
        u.politicaAceptadaEn = Instant.now();
        u.politicaVersion = politicaVersion;
    }

    @Transactional
    public void verificarEmail(String rawToken) {
        TokenUsuario token = tokenService.consumeOneTimeToken(
                rawToken, Set.of(TipoToken.VERIFICACION_EMAIL, TipoToken.CAMBIO_EMAIL));
        if (token == null) {
            throw error(410, "token-invalido-o-expirado", "Token inválido o expirado");
        }
        Usuario u = token.usuario;
        if (token.tipo == TipoToken.CAMBIO_EMAIL) {
            aplicarCambioEmail(u, token.emailDestino);
        }
        u.emailVerificado = true;
        LOG.infof("Email verificado: usuario id=%d", u.id);
    }

    /** El JWT identifica al usuario por correo: al cambiarlo se cierran las sesiones abiertas. */
    private void aplicarCambioEmail(Usuario u, String nuevo) {
        if (usuarioRepo.isEmailTaken(nuevo)) {
            throw emailOcupado();
        }
        u.email = UsuarioRepository.normalizarEmail(nuevo);
        try {
            usuarioRepo.flush();
        } catch (ConstraintViolationException e) {
            // Otra transacción ocupó el correo entre la comprobación y el UPDATE (UNIQUE usuario.email).
            throw emailOcupado();
        }
        tokenService.revokeAllRefreshTokensForUser(u.id);
        // Los enlaces de restablecer pendientes se enviaron al correo anterior.
        tokenService.invalidarPendientes(u.id, TipoToken.RESET_PASSWORD);
    }

    private static ProblemaException emailOcupado() {
        return ProblemaException.conflicto(
                "email-ya-registrado", "El correo ya está en uso por otra cuenta; su correo actual no cambia");
    }

    /** Nunca dice si reenvió: un 429 solo para las cuentas sin verificar revelaría que existen. */
    @Transactional
    public void reenviarVerificacion(String email, Duration cooldown) {
        var optUser = usuarioRepo.findByEmail(email);
        if (optUser.isEmpty()) {
            // Anti-enumeration: just return 202 silently; caller sends 202
            return;
        }
        Usuario u = optUser.get();
        if (u.emailVerificado) {
            return; // already verified — silently ignore
        }

        if (tienePendienteReciente(u, TipoToken.VERIFICACION_EMAIL, cooldown)) {
            return;
        }

        Instant expiresAt = Instant.now().plus(tokenService.verificacionTtl());
        String raw = tokenService.issueOneTimeToken(
                u, TipoToken.VERIFICACION_EMAIL, tokenService.verificacionTtl(), u.email);
        enviadorCorreo.enviarVerificacion(u.email, raw, expiresAt);
        LOG.infof("Verificación reenviada: usuario id=%d", u.id);
    }

    // -----------------------------------------------------------------------
    // Login / refresh / logout
    // -----------------------------------------------------------------------

    @Transactional
    public TokenResponse login(LoginRequest req) {
        // Plan 045: un correo bloqueado responde 429 aunque la clave sea correcta, exista o no.
        limiteIntentos.verificarNoBloqueado(req.email());
        var optUser = usuarioRepo.findByEmail(req.email());

        if (optUser.isEmpty()) {
            // Constant-time defence: run a dummy verify
            passwordService.verify(req.password(), DUMMY_HASH);
            limiteIntentos.registrarFallo(req.email());
            throw error(401, "credenciales-invalidas", "Correo o contraseña incorrectos");
        }

        Usuario u = optUser.get();
        if (!passwordService.verify(req.password(), u.passwordHash)) {
            limiteIntentos.registrarFallo(req.email());
            throw error(401, "credenciales-invalidas", "Correo o contraseña incorrectos");
        }
        limiteIntentos.limpiar(req.email());
        if (!u.emailVerificado) {
            throw error(403, "email-no-verificado", "El correo no ha sido verificado");
        }
        if (!u.activo) {
            throw error(403, "cuenta-desactivada", "La cuenta está desactivada");
        }
        exigirClavePropia(u);

        String accessToken = tokenService.mintAccessToken(u);
        String refreshRaw = tokenService.issueRefreshToken(u, req.recordarSesion());
        LOG.infof("Login exitoso: usuario id=%d", u.id);
        logActividadService.emitir(u.id, EventoLogActividad.AUTH_LOGIN, "auth", null, Map.of("resultado", "ok"));

        return new TokenResponse(accessToken, tokenService.accessTokenTtlSeconds(), refreshRaw, toUsuarioResponse(u));
    }

    @Transactional
    public TokenResponse refresh(String rawRefreshToken) {
        var optUser = tokenService.findUsuarioByRefreshToken(rawRefreshToken);
        if (optUser.isEmpty()) {
            throw error(401, "token-invalido-o-expirado", "Refresh token inválido o expirado");
        }
        Usuario u = optUser.get();
        if (!u.activo) {
            throw error(403, "cuenta-desactivada", "La cuenta está desactivada");
        }
        exigirClavePropia(u);

        // Rotate: revoke old, issue new
        var optNewRaw = tokenService.rotateRefreshToken(rawRefreshToken);
        if (optNewRaw.isEmpty()) {
            throw error(401, "token-invalido-o-expirado", "Refresh token inválido o expirado");
        }

        String newAccessToken = tokenService.mintAccessToken(u);
        LOG.infof("Token renovado: usuario id=%d", u.id);

        return new TokenResponse(
                newAccessToken, tokenService.accessTokenTtlSeconds(), optNewRaw.get(), toUsuarioResponse(u));
    }

    /** Un token desconocido o ya revocado no se distingue en la respuesta ni escribe en la bitácora. */
    @Transactional
    public void logout(String rawRefreshToken) {
        tokenService.revokeRefreshToken(rawRefreshToken).ifPresent(usuarioId -> {
            LOG.info("Logout: refresh token revocado");
            logActividadService.emitir(
                    usuarioId, EventoLogActividad.AUTH_LOGOUT, "auth", null, Map.of("resultado", "ok"));
        });
    }

    // -----------------------------------------------------------------------
    // Password recovery
    // -----------------------------------------------------------------------

    /** Solo vale el último enlace y no se envía otro hasta pasada la espera. La respuesta es siempre la misma. */
    @Transactional
    public void iniciarRecuperacion(String email, Duration cooldown) {
        var optUser = usuarioRepo.findByEmail(email);
        if (optUser.isEmpty()) {
            // Anti-enumeration: do nothing, caller always returns 202
            return;
        }
        Usuario u = optUser.get();
        // Dos peticiones a la vez, o una con la baja de la cuenta, pasan de una en una.
        usuarioRepo.getEntityManager().refresh(u, LockModeType.PESSIMISTIC_WRITE);
        if (!u.activo || tienePendienteReciente(u, TipoToken.RESET_PASSWORD, cooldown)) {
            return;
        }
        tokenService.invalidarPendientes(u.id, TipoToken.RESET_PASSWORD);
        Instant expiresAt = Instant.now().plus(tokenService.resetTtl());
        String raw = tokenService.issueOneTimeToken(u, TipoToken.RESET_PASSWORD, tokenService.resetTtl(), u.email);
        enviadorCorreo.enviarReset(u.email, raw, expiresAt);
        LOG.infof("Recuperación iniciada: usuario id=%d", u.id);
    }

    @Transactional
    public void restablecerPassword(RestablecerPasswordRequest req) {
        if (!req.password().equals(req.passwordConfirmacion())) {
            throw error(400, "validacion", "Las contraseñas no coinciden");
        }
        if (!PasswordPolicy.isValid(req.password())) {
            throw error(400, "validacion", "La contraseña debe tener al menos 8 caracteres, una letra y un número");
        }

        Long uid = tokenService.consumeOneTimeToken(req.token(), TipoToken.RESET_PASSWORD);
        if (uid == null) {
            throw error(410, "token-invalido-o-expirado", "Token inválido o expirado");
        }

        Usuario u = usuarioRepo.findById(uid);
        u.passwordHash = passwordService.hash(req.password());
        cerrarAccesosAnteriores(uid);
        LOG.infof("Password restablecido: usuario id=%d", uid);
        logActividadService.emitir(
                uid, EventoLogActividad.AUTH_PASSWORD_CAMBIADA, "auth", null, Map.of("origen", "reset"));
    }

    // -----------------------------------------------------------------------
    // Invitation acceptance
    // -----------------------------------------------------------------------

    @Transactional
    public void aceptarInvitacion(AceptarInvitacionRequest req) {
        if (!req.password().equals(req.passwordConfirmacion())) {
            throw error(400, "validacion", "Las contraseñas no coinciden");
        }
        if (!PasswordPolicy.isValid(req.password())) {
            throw error(400, "validacion", "La contraseña debe tener al menos 8 caracteres, una letra y un número");
        }

        Long uid = tokenService.consumeOneTimeToken(req.token(), TipoToken.INVITACION);
        if (uid == null) {
            throw error(410, "token-invalido-o-expirado", "Token de invitación inválido o expirado");
        }

        Usuario u = usuarioRepo.findById(uid);
        u.passwordHash = passwordService.hash(req.password());
        registrarConsentimiento(u);
        u.emailVerificado = true; // invitation implies admin vouched for the email
        u.activo = true;
        LOG.infof("Invitación aceptada: usuario id=%d", uid);
        logActividadService.emitir(
                uid, EventoLogActividad.USUARIO_ACTIVADO, "usuario", u.publicId, Map.of("origen", "invitacion"));
    }

    // -----------------------------------------------------------------------
    // Profile operations (called from PerfilResource)
    // -----------------------------------------------------------------------

    public PerfilResponse leerPerfil(String email) {
        var u = usuarioRepo.findByEmail(email).orElseThrow(() -> error(404, "no-encontrado", "Usuario no encontrado"));
        return new PerfilResponse(u.id, u.nombre, u.email, u.rol.name(), u.createdAt);
    }

    @Transactional
    public PerfilResponse actualizarPerfil(String currentEmail, PerfilActualizarRequest req) {
        var u = usuarioRepo
                .findByEmail(currentEmail)
                .orElseThrow(() -> error(404, "no-encontrado", "Usuario no encontrado"));

        boolean emailChanged = !req.email().equalsIgnoreCase(currentEmail);
        if (emailChanged && usuarioRepo.isEmailTaken(req.email())) {
            throw error(400, "validacion", "El correo ya está en uso");
        }

        u.nombre = req.nombre();
        if (emailChanged) {
            // D-03: New email requires re-verification; account keeps operating with old email
            tokenService.invalidarPendientes(u.id, TipoToken.CAMBIO_EMAIL);
            Instant expiresAt = Instant.now().plus(tokenService.verificacionTtl());
            String raw = tokenService.issueOneTimeToken(
                    u, TipoToken.CAMBIO_EMAIL, tokenService.verificacionTtl(), req.email());
            enviadorCorreo.enviarVerificacion(req.email(), raw, expiresAt);
            LOG.infof("Cambio de email iniciado: usuario id=%d", u.id);
        }

        return new PerfilResponse(u.id, u.nombre, u.email, u.rol.name(), u.createdAt);
    }

    @Transactional
    public void cambiarPassword(String email, PasswordCambiarRequest req) {
        if (!req.passwordNueva().equals(req.passwordConfirmacion())) {
            throw error(400, "validacion", "Las contraseñas no coinciden");
        }
        if (!PasswordPolicy.isValid(req.passwordNueva())) {
            throw error(400, "validacion", "La contraseña debe tener al menos 8 caracteres, una letra y un número");
        }

        var u = usuarioRepo.findByEmail(email).orElseThrow(() -> error(404, "no-encontrado", "Usuario no encontrado"));

        if (!passwordService.verify(req.passwordActual(), u.passwordHash)) {
            throw error(401, "credenciales-invalidas", "Contraseña actual incorrecta");
        }

        u.passwordHash = passwordService.hash(req.passwordNueva());
        cerrarAccesosAnteriores(u.id);
        LOG.infof("Password cambiado: usuario id=%d", u.id);
        logActividadService.emitir(
                u.id, EventoLogActividad.AUTH_PASSWORD_CAMBIADA, "auth", null, Map.of("origen", "perfil"));
    }

    // -----------------------------------------------------------------------
    // Helpers
    // -----------------------------------------------------------------------

    /** Si el último enlace de ese tipo sigue sin usar y se envió hace menos de {@code cooldown}. */
    private boolean tienePendienteReciente(Usuario u, TipoToken tipo, Duration cooldown) {
        TokenUsuario ultimo = tokenService.findLatestToken(u.id, tipo);
        return ultimo != null
                && ultimo.usadoEn == null
                && ultimo.createdAt.isAfter(Instant.now().minus(cooldown));
    }

    /**
     * Al cambiar la contraseña se cierran las sesiones (D-03) y se anulan los enlaces pendientes que
     * también darían acceso a la cuenta (H-6.3): restablecer la contraseña y cambiar el correo.
     */
    private void cerrarAccesosAnteriores(Long usuarioId) {
        tokenService.revokeAllRefreshTokensForUser(usuarioId);
        tokenService.invalidarPendientes(usuarioId, TipoToken.RESET_PASSWORD);
        tokenService.invalidarPendientes(usuarioId, TipoToken.CAMBIO_EMAIL);
    }

    /**
     * En producción un administrador no entra ni renueva la sesión con una contraseña de prueba pública (plan 059).
     * Se mira el hash y no el correo ni cómo llegó ahí: cubre también el cambio de contraseña, el enlace de
     * recuperación, la invitación y el ascenso de otra cuenta. No escribe nada.
     */
    private void exigirClavePropia(Usuario u) {
        if (prod && u.rol == Rol.SUPER_ADMIN && cuentasSembradas.tieneClavePublica(u.passwordHash)) {
            throw error(
                    403,
                    "clave-publica",
                    "Esta cuenta de administrador tiene una contraseña de prueba, que es pública. Restablézcala desde el "
                            + "enlace de recuperación o, si es " + CuentasSembradas.ADMIN
                            + ", defina SEED_ADMIN_PASSWORD y reinicie el servidor.");
        }
    }

    private static UsuarioResponse toUsuarioResponse(Usuario u) {
        return new UsuarioResponse(u.id, u.nombre, u.email, u.rol.name(), u.emailVerificado);
    }

    private static WebApplicationException error(int status, String codigo, String mensaje) {
        var payload = new ErrorPayload(codigo, mensaje);
        return new WebApplicationException(
                Response.status(status).entity(payload).build());
    }
}
