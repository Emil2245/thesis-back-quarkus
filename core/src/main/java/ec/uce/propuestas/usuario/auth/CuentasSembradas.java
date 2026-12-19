package ec.uce.propuestas.usuario.auth;

import ec.uce.propuestas.usuario.UsuarioRepository;
import io.quarkus.runtime.StartupEvent;
import io.quarkus.runtime.configuration.ConfigUtils;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import java.time.Instant;
import java.util.Optional;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.jboss.logging.Logger;

/**
 * V004 crea tres cuentas con claves públicas en todo entorno. Al arrancar (después de Flyway) se
 * reemplaza la clave por la configurada o, en producción, se desactiva la cuenta. Solo se toca una
 * cuenta que conserve el hash público; el UPDATE condicionado lo hace seguro con varias réplicas.
 */
@ApplicationScoped
public class CuentasSembradas {

    private static final Logger LOG = Logger.getLogger(CuentasSembradas.class);

    static final String HASH_ADMIN = "$2a$10$ICytk6EFWtI9yMIFLMXDYu1EuYl1ArC8j/iz6/k/pbjJ3VN86MtNW";
    static final String HASH_DEMO = "$2a$10$/G0fi1F1UeHBY4EKawPVxOyZyMNSrfCW7tRW/SCGA86VGIHRUB4.i";

    @Inject
    UsuarioRepository usuarioRepo;

    @Inject
    PasswordService passwordService;

    @Inject
    TokenService tokenService;

    @ConfigProperty(name = "app.seed.admin-password")
    Optional<String> claveAdmin;

    @ConfigProperty(name = "app.seed.john-password")
    Optional<String> claveJohn;

    @ConfigProperty(name = "app.seed.ana-password")
    Optional<String> claveAna;

    @Transactional
    void alArrancar(@Observes StartupEvent evento) {
        aplicar(ConfigUtils.isProfileActive("prod"), claveAdmin, claveJohn, claveAna);
    }

    @Transactional
    void aplicar(boolean prod, Optional<String> admin, Optional<String> john, Optional<String> ana) {
        asegurar(prod, "admin@uce.edu.ec", HASH_ADMIN, "SEED_ADMIN_PASSWORD", admin);
        asegurar(prod, "john@uce.edu.ec", HASH_DEMO, "SEED_JOHN_PASSWORD", john);
        asegurar(prod, "ana@gmail.com", HASH_DEMO, "SEED_ANA_PASSWORD", ana);
    }

    private void asegurar(boolean prod, String email, String hashPublico, String variable, Optional<String> clave) {
        if (clave.isEmpty() && !prod) {
            return;
        }
        var cuenta = usuarioRepo.findByEmail(email).filter(u -> hashPublico.equals(u.passwordHash));
        if (cuenta.isEmpty()) {
            return;
        }
        // La clave pública no vale como reemplazo aunque cumpla la política.
        boolean valida = clave.filter(PasswordPolicy::isValid)
                .filter(c -> !passwordService.verify(c, hashPublico))
                .isPresent();
        if (valida) {
            int cambiadas = usuarioRepo.update(
                    "passwordHash = ?1, activo = true, updatedAt = ?2 where email = ?3 and passwordHash = ?4",
                    passwordService.hash(clave.get()),
                    Instant.now(),
                    email,
                    hashPublico);
            if (cambiadas == 1) {
                // D-03: las sesiones abiertas con la clave pública dejan de renovarse
                tokenService.revokeAllRefreshTokensForUser(cuenta.get().id);
                LOG.infof("Cuenta sembrada %s: clave pública reemplazada por la de %s", email, variable);
            }
            return;
        }
        String motivo = clave.isEmpty() ? "falta la variable" : "es pública o incumple la política la clave de";
        if (!prod) {
            LOG.warnf("Cuenta sembrada %s sin cambios: %s %s", email, motivo, variable);
            return;
        }
        int desactivadas = usuarioRepo.update(
                "activo = false, updatedAt = ?1 where email = ?2 and passwordHash = ?3",
                Instant.now(),
                email,
                hashPublico);
        if (desactivadas == 1) {
            tokenService.revokeAllRefreshTokensForUser(cuenta.get().id);
            LOG.warnf("Cuenta sembrada %s desactivada: %s %s", email, motivo, variable);
        }
    }
}
