package ec.uce.propuestas.documentos;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import jakarta.ws.rs.WebApplicationException;
import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class LimiteGeneracionTest {

    @Test
    void nuncaGeneraMasDeLasPermitidasALaVez() throws Exception {
        var limite = new LimiteGeneracion(2, Duration.ofSeconds(10));
        var enCurso = new AtomicInteger();
        var maximo = new AtomicInteger();
        try (var pool = Executors.newFixedThreadPool(8)) {
            var tareas = new java.util.ArrayList<java.util.concurrent.Future<Integer>>();
            for (int i = 0; i < 8; i++) {
                tareas.add(pool.submit(() -> limite.ejecutar(() -> {
                    maximo.accumulateAndGet(enCurso.incrementAndGet(), Math::max);
                    try {
                        Thread.sleep(50);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                    enCurso.decrementAndGet();
                    return 1;
                })));
            }
            int hechas = 0;
            for (var t : tareas) hechas += t.get(10, TimeUnit.SECONDS);
            assertEquals(8, hechas, "las que esperan turno también se generan");
        }
        assertEquals(2, maximo.get());
    }

    @Test
    void sinTurnoEnElPlazoResponde503ConRetryAfter() throws Exception {
        var limite = new LimiteGeneracion(1, Duration.ofMillis(100));
        var ocupado = new CountDownLatch(1);
        var soltar = new CountDownLatch(1);
        try (var pool = Executors.newSingleThreadExecutor()) {
            pool.submit(() -> limite.ejecutar(() -> {
                ocupado.countDown();
                try {
                    soltar.await(5, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                return null;
            }));
            assertTrue(ocupado.await(5, TimeUnit.SECONDS));
            var error = assertThrows(WebApplicationException.class, () -> limite.ejecutar(() -> "no"));
            assertEquals(503, error.getResponse().getStatus());
            assertEquals("5", error.getResponse().getHeaderString("Retry-After"));
            soltar.countDown();
        }
        assertEquals("sí", limite.ejecutar(() -> "sí"), "el turno se libera al terminar");
    }

    @Test
    void unFalloLiberaElTurno() {
        var limite = new LimiteGeneracion(1, Duration.ofMillis(100));
        assertThrows(
                IllegalStateException.class,
                () -> limite.ejecutar(() -> {
                    throw new IllegalStateException("render");
                }));
        assertEquals("sí", limite.ejecutar(() -> "sí"));
    }
}
