package ec.uce.propuestas.presupuesto.resource;

import static org.junit.jupiter.api.Assertions.assertEquals;

import ec.uce.propuestas.support.ObraApi;
import ec.uce.propuestas.usuario.auth.RecordingEnviadorCorreo;
import io.quarkus.test.junit.QuarkusTest;
import io.restassured.path.json.JsonPath;
import io.restassured.response.Response;
import jakarta.inject.Inject;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.IntFunction;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInfo;

/** H-7.1 — dos ediciones simultáneas del mismo presupuesto se atienden una tras otra, sin 500. */
@QuarkusTest
class EdicionSimultaneaIT {

    private static final int RONDAS = 8;

    @Inject
    RecordingEnviadorCorreo mailbox;

    private ObraApi obra;
    private String capitulo;
    private List<String> rubros;

    /** Dos APU de 100 (+5 % HM = 105 cada uno) y un rubro de cada uno, con cronograma. */
    @BeforeEach
    void armarObra(TestInfo prueba) {
        obra = ObraApi.nueva(
                mailbox, "h71-" + prueba.getTestMethod().orElseThrow().getName().hashCode() + "@ex.com");
        String mo = obra.insumo("MO-1", "MANO_OBRA", "10");
        capitulo = obra.capitulo("Obra");
        for (String codigo : List.of("A1", "A2")) {
            String apu = obra.apu(codigo);
            obra.fila(apu, "MANO_OBRA", mo, "10", "1");
            obra.rubro(capitulo, apu, "100");
        }
        obra.cronograma(4);
        rubros = obra.arbol(obra.presupuestoId).getList("capitulos[0].rubros.id");
    }

    @Test
    void dos_cantidades_a_la_vez_se_guardan_las_dos() throws Exception {
        aLaVez(
                i -> obra.cambiarCantidad(capitulo, rubros.get(0), String.valueOf(10 + i)),
                i -> obra.cambiarCantidad(capitulo, rubros.get(1), String.valueOf(20 + i)),
                i -> assertTotal(new BigDecimal(105 * (30 + 2 * i))));
    }

    @Test
    void cantidad_y_herramienta_menor_a_la_vez() throws Exception {
        aLaVez(
                i -> obra.cambiarCantidad(capitulo, rubros.get(1), String.valueOf(100 + i)),
                i -> obra.cambiarHerramientaMenor(i % 2 == 0 ? "0.2000" : "0.1000"),
                i -> assertTotal(new BigDecimal((i % 2 == 0 ? 120 : 110) * (200 + i))));
    }

    @Test
    void capitulo_nuevo_y_cantidad_a_la_vez() throws Exception {
        aLaVez(
                i -> crearCapitulo("Capítulo " + i),
                i -> obra.cambiarCantidad(capitulo, rubros.get(0), String.valueOf(10 + i)),
                i -> {
                    assertTotal(new BigDecimal(105 * (110 + i)));
                    assertEquals(
                            2 + i,
                            obra.arbol(obra.presupuestoId).getList("capitulos").size());
                });
    }

    @Test
    void dos_capitulos_nuevos_a_la_vez_reciben_items_consecutivos() throws Exception {
        aLaVez(i -> crearCapitulo("X" + i), i -> crearCapitulo("Y" + i), i -> {
            List<String> items = obra.arbol(obra.presupuestoId).getList("capitulos.item");
            assertEquals(
                    java.util.stream.IntStream.rangeClosed(1, 3 + 2 * i)
                            .mapToObj(String::valueOf)
                            .toList(),
                    items);
        });
    }

    private Response crearCapitulo(String descripcion) {
        return obra.req()
                .body(Map.of("descripcion", descripcion))
                .post("/api/v1/presupuestos/" + obra.presupuestoId + "/capitulos");
    }

    private void assertTotal(BigDecimal esperado) {
        JsonPath arbol = obra.arbol(obra.presupuestoId);
        assertEquals(
                0,
                esperado.compareTo(new BigDecimal(arbol.getString("totalGeneral"))),
                () -> esperado + " != " + arbol.getString("totalGeneral"));
        BigDecimal suma = arbol.getList("capitulos.rubros.flatten().precioTotal", String.class).stream()
                .map(BigDecimal::new)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        assertEquals(0, esperado.compareTo(suma));
    }

    private interface Comprobacion {
        void ronda(int i);
    }

    private static void aLaVez(IntFunction<Response> a, IntFunction<Response> b, Comprobacion despues)
            throws Exception {
        try (ExecutorService hilos = Executors.newFixedThreadPool(2)) {
            for (int i = 0; i < RONDAS; i++) {
                int ronda = i;
                CountDownLatch salida = new CountDownLatch(1);
                Future<Response> primera = hilos.submit(() -> {
                    salida.await();
                    return a.apply(ronda);
                });
                Future<Response> segunda = hilos.submit(() -> {
                    salida.await();
                    return b.apply(ronda);
                });
                salida.countDown();
                for (Future<Response> f : List.of(primera, segunda)) {
                    int estado = f.get().statusCode();
                    assertEquals(2, estado / 100, "ronda " + ronda + ": " + estado);
                }
                despues.ronda(ronda);
            }
        }
    }
}
