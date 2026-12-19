package ec.uce.propuestas.usuario.auth;

import ec.uce.propuestas.common.ErrorPayload;
import io.quarkus.hibernate.orm.panache.Panache;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.persistence.EntityManager;
import jakarta.transaction.Transactional;
import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.Response;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.jboss.logging.Logger;

/**
 * Plan 045 — límite de intentos de inicio de sesión.
 *
 * <p>Un contador por correo (en minúsculas) en {@code intento_inicio_sesion}, en PostgreSQL porque
 * Core corre con varias réplicas: un contador en memoria no limitaría nada. Tras {@code max-fallos}
 * fallos dentro de {@code ventana}, el correo queda bloqueado durante {@code bloqueo}: responde
 * {@code 429 demasiados-intentos} con {@code Retry-After}, también con la clave correcta y también
 * si el correo no existe (no revela cuentas).
 *
 * <p>Los fallos se guardan en una transacción propia: el inicio de sesión fallido lanza una
 * excepción que deshace la transacción del login, y con ella se perdería el contador.
 */
@ApplicationScoped
public class LimiteIntentosService {

    private static final Logger LOG = Logger.getLogger(LimiteIntentosService.class);

    @ConfigProperty(name = "app.auth.login.max-fallos", defaultValue = "5")
    int maxFallos;

    @ConfigProperty(name = "app.auth.login.ventana", defaultValue = "PT15M")
    Duration ventana;

    @ConfigProperty(name = "app.auth.login.bloqueo", defaultValue = "PT15M")
    Duration bloqueo;

    /** Lanza 429 si el correo está bloqueado ahora. */
    @Transactional
    public void verificarNoBloqueado(String email) {
        var filas = em().createNativeQuery(
                        "SELECT bloqueado_hasta FROM intento_inicio_sesion WHERE email = :email AND bloqueado_hasta > now()")
                .setParameter("email", clave(email))
                .getResultList();
        if (filas.isEmpty()) return;
        Instant hasta = aInstant(filas.get(0));
        long segundos = Math.max(1, Duration.between(Instant.now(), hasta).toSeconds());
        throw bloqueado(segundos);
    }

    /**
     * Suma un fallo y, al llegar al máximo, bloquea el correo. Un fallo fuera de la ventana empieza
     * una cuenta nueva. Devuelve {@code true} si este fallo activó el bloqueo.
     */
    @Transactional(Transactional.TxType.REQUIRES_NEW)
    public boolean registrarFallo(String email) {
        // El UPSERT toma el candado de la fila: dos réplicas a la vez no se pisan la cuenta.
        Number fallos = (Number) em().createNativeQuery("""
                        INSERT INTO intento_inicio_sesion AS i (email, fallos, ventana_inicio)
                        VALUES (:email, 1, now())
                        ON CONFLICT (email) DO UPDATE SET
                            fallos = CASE WHEN i.ventana_inicio < now() - make_interval(secs => :ventana)
                                          THEN 1 ELSE i.fallos + 1 END,
                            ventana_inicio = CASE WHEN i.ventana_inicio < now() - make_interval(secs => :ventana)
                                                  THEN now() ELSE i.ventana_inicio END
                        RETURNING fallos
                        """)
                .setParameter("email", clave(email))
                .setParameter("ventana", (double) ventana.toSeconds())
                .getSingleResult();
        if (fallos.intValue() < maxFallos) return false;
        em().createNativeQuery("""
                        UPDATE intento_inicio_sesion
                        SET bloqueado_hasta = now() + make_interval(secs => :bloqueo), fallos = 0, ventana_inicio = now()
                        WHERE email = :email
                        """)
                .setParameter("email", clave(email))
                .setParameter("bloqueo", (double) bloqueo.toSeconds())
                .executeUpdate();
        // Sin el correo en el registro: es un dato personal.
        LOG.warnf("Inicio de sesión bloqueado %d min tras %d fallos seguidos", bloqueo.toMinutes(), maxFallos);
        return true;
    }

    /** Un inicio de sesión correcto borra la cuenta de fallos. */
    @Transactional
    public void limpiar(String email) {
        em().createNativeQuery("DELETE FROM intento_inicio_sesion WHERE email = :email")
                .setParameter("email", clave(email))
                .executeUpdate();
    }

    WebApplicationException bloqueado(long segundos) {
        long minutos = Math.max(1, (segundos + 59) / 60);
        var payload = new ErrorPayload(
                "demasiados-intentos",
                "Demasiados intentos fallidos. Espere " + minutos + (minutos == 1 ? " minuto" : " minutos")
                        + " antes de volver a intentarlo.");
        return new WebApplicationException(Response.status(429)
                .header(HttpHeaders.RETRY_AFTER, String.valueOf(segundos))
                .entity(payload)
                .build());
    }

    long bloqueoSegundos() {
        return bloqueo.toSeconds();
    }

    // Como los repositorios Panache: sin inyectar, para que los perfiles de prueba sin ORM arranquen.
    private static EntityManager em() {
        return Panache.getEntityManager();
    }

    private static String clave(String email) {
        return email.trim().toLowerCase(Locale.ROOT);
    }

    private static Instant aInstant(Object valor) {
        if (valor instanceof Instant i) return i;
        if (valor instanceof java.time.OffsetDateTime o) return o.toInstant();
        if (valor instanceof Timestamp t) return t.toInstant();
        throw new IllegalStateException("Tipo inesperado para bloqueado_hasta: " + valor.getClass());
    }
}
