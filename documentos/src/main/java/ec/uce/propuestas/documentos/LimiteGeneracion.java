package ec.uce.propuestas.documentos;

import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.core.Response;
import java.time.Duration;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import org.eclipse.microprofile.config.inject.ConfigProperty;

/**
 * Limita las generaciones simultáneas de cada réplica. Cada una arma el archivo entero en memoria
 * (POI y OpenPDF), así que sin límite la memoria crece con la concurrencia: con 10 exportaciones
 * de APUs de 298 rubros a la vez el pod moría por OOM. Las que no consiguen turno esperan; si la
 * espera se agota responden 503 con Retry-After, que Core traduce a «documentos-no-disponible».
 */
@Singleton
public class LimiteGeneracion {
    private final Semaphore turnos;
    private final long esperaMs;

    @Inject
    LimiteGeneracion(
            @ConfigProperty(name = "documentos.generacion.concurrencia", defaultValue = "2") int concurrencia,
            @ConfigProperty(name = "documentos.generacion.espera", defaultValue = "PT15S") Duration espera) {
        if (concurrencia < 1 || espera.isNegative()) {
            throw new IllegalArgumentException("Límite de generación inválido");
        }
        this.turnos = new Semaphore(concurrencia, true);
        this.esperaMs = espera.toMillis();
    }

    <T> T ejecutar(Supplier<T> generacion) {
        boolean concedido;
        try {
            concedido = turnos.tryAcquire(esperaMs, TimeUnit.MILLISECONDS);
        } catch (InterruptedException interrumpido) {
            Thread.currentThread().interrupt();
            throw ocupado();
        }
        if (!concedido) {
            throw ocupado();
        }
        try {
            return generacion.get();
        } finally {
            turnos.release();
        }
    }

    private static WebApplicationException ocupado() {
        return new WebApplicationException(Response.status(Response.Status.SERVICE_UNAVAILABLE)
                .header("Retry-After", "5")
                .build());
    }
}
