package ec.uce.propuestas.usuario.auth;

import ec.uce.propuestas.usuario.Rol;
import ec.uce.propuestas.usuario.UsuarioRepository;
import io.quarkus.runtime.StartupEvent;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.jboss.logging.Logger;

/**
 * Cuentas de {@code scripts/cuentas-de-prueba.sql}, con claves públicas (plan 059). Al arrancar, la clave pública del
 * administrador se reemplaza por {@code SEED_ADMIN_PASSWORD}. Si conserva una pública en producción, quien le impide
 * entrar es {@link AuthService}.
 */
@ApplicationScoped
public class CuentasSembradas {

    private static final Logger LOG = Logger.getLogger(CuentasSembradas.class);

    static final String ADMIN = "admin@uce.edu.ec";

    /** Publicadas en {@code docs/04-SEED-ESCENARIOS.md}. */
    static final List<String> CLAVES_PUBLICAS = List.of("admin", "User123123");

    @Inject
    UsuarioRepository usuarioRepo;

    @Inject
    PasswordService passwordService;

    @Inject
    TokenService tokenService;

    @ConfigProperty(name = "app.seed.admin-password")
    Optional<String> claveAdmin;

    @Transactional
    void alArrancar(@Observes StartupEvent evento) {
        if (claveAdmin.isEmpty()) {
            return;
        }
        var cuenta = usuarioRepo
                .findByEmail(ADMIN)
                .filter(u -> u.rol == Rol.SUPER_ADMIN && tieneClavePublica(u.passwordHash));
        if (cuenta.isEmpty()) {
            return;
        }
        String clave = claveAdmin.get();
        if (!PasswordPolicy.isValid(clave) || CLAVES_PUBLICAS.contains(clave)) {
            LOG.warnf(
                    "%s sigue con una clave pública: la de SEED_ADMIN_PASSWORD es pública o incumple la política",
                    ADMIN);
            return;
        }
        // No cambia «activo»: una cuenta dada de baja sigue de baja. La condición lo hace seguro con varias réplicas.
        int cambiadas = usuarioRepo.update(
                "passwordHash = ?1, updatedAt = ?2 where id = ?3 and passwordHash = ?4",
                passwordService.hash(clave),
                Instant.now(),
                cuenta.get().id,
                cuenta.get().passwordHash);
        if (cambiadas == 1) {
            // D-03: las sesiones abiertas con la clave pública dejan de renovarse
            tokenService.revokeAllRefreshTokensForUser(cuenta.get().id);
            LOG.infof("%s: clave pública reemplazada por la de SEED_ADMIN_PASSWORD", ADMIN);
        }
    }

    boolean tieneClavePublica(String hash) {
        return CLAVES_PUBLICAS.stream().anyMatch(clave -> passwordService.verify(clave, hash));
    }
}
