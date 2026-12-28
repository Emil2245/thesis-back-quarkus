package ec.uce.propuestas.usuario.auth;

import ec.uce.propuestas.usuario.Rol;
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
 * Cuentas de {@code scripts/cuentas-de-prueba.sql}, con claves públicas (plan 059). Con {@code SEED_*_PASSWORD} se
 * reemplaza la clave pública. En producción, un administrador que la conserve queda desactivado; John y Ana, que son
 * usuarios normales, pueden usarla. Solo se toca una cuenta con su hash público, y el UPDATE condicionado lo hace
 * seguro con varias réplicas.
 *
 * <p>Se revisa al arrancar y también al entrar o renovar la sesión: el script suele ejecutarse con Core ya en
 * marcha, y otro administrador puede ascender a John o a Ana en cualquier momento.
 */
@ApplicationScoped
public class CuentasSembradas {

    private static final Logger LOG = Logger.getLogger(CuentasSembradas.class);

    static final String ADMIN = "admin@uce.edu.ec";
    static final String JOHN = "john@uce.edu.ec";
    static final String ANA = "ana@gmail.com";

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

    boolean prod = ConfigUtils.isProfileActive("prod");

    @Transactional
    void alArrancar(@Observes StartupEvent evento) {
        revisar(ADMIN);
        revisar(JOHN);
        revisar(ANA);
    }

    /**
     * Devuelve si cambió la cuenta, y con ello revocó sus sesiones. En transacción propia: el rechazo que viene
     * después no debe deshacer el cambio.
     */
    @Transactional(Transactional.TxType.REQUIRES_NEW)
    public boolean revisarAlEntrar(String email) {
        return revisar(UsuarioRepository.normalizarEmail(email));
    }

    private boolean revisar(String email) {
        return switch (email) {
            case ADMIN -> asegurar(ADMIN, HASH_ADMIN, "SEED_ADMIN_PASSWORD", claveAdmin);
            case JOHN -> asegurar(JOHN, HASH_DEMO, "SEED_JOHN_PASSWORD", claveJohn);
            case ANA -> asegurar(ANA, HASH_DEMO, "SEED_ANA_PASSWORD", claveAna);
            default -> false;
        };
    }

    private boolean asegurar(String email, String hashPublico, String variable, Optional<String> clave) {
        if (clave.isEmpty() && !prod) {
            return false;
        }
        var cuenta = usuarioRepo.findByEmail(email).filter(u -> hashPublico.equals(u.passwordHash));
        if (cuenta.isEmpty()) {
            return false;
        }
        // La clave pública no vale como reemplazo aunque cumpla la política.
        boolean valida = clave.filter(PasswordPolicy::isValid)
                .filter(c -> !passwordService.verify(c, HASH_DEMO))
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
                LOG.infof("Cuenta de prueba %s: clave pública reemplazada por la de %s", email, variable);
            }
            return cambiadas == 1;
        }
        String motivo = clave.isEmpty() ? "falta la variable" : "es pública o incumple la política la clave de";
        if (prod && cuenta.get().rol == Rol.SUPER_ADMIN) {
            int desactivadas = usuarioRepo.update(
                    "activo = false, updatedAt = ?1 where email = ?2 and passwordHash = ?3 and activo",
                    Instant.now(),
                    email,
                    hashPublico);
            if (desactivadas == 1) {
                tokenService.revokeAllRefreshTokensForUser(cuenta.get().id);
                LOG.warnf("Cuenta de prueba %s desactivada: %s %s", email, motivo, variable);
            }
            return desactivadas == 1;
        }
        if (clave.isPresent()) {
            LOG.warnf("Cuenta de prueba %s sin cambios: %s %s", email, motivo, variable);
        }
        return false;
    }
}
