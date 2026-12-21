package ec.uce.propuestas.proyecto.service;

import static org.junit.jupiter.api.Assertions.assertEquals;

import ec.uce.propuestas.support.ObraApi;
import ec.uce.propuestas.usuario.auth.RecordingEnviadorCorreo;
import io.quarkus.test.junit.QuarkusTest;
import io.restassured.path.json.JsonPath;
import jakarta.inject.Inject;
import java.math.BigDecimal;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;

/** H-2.1 — cambiar el %HM del proyecto recalcula todas sus versiones, igual que el %CI. */
@QuarkusTest
class HerramientaMenorRecalculoIT {

    @Inject
    RecordingEnviadorCorreo mailbox;

    @Test
    void cambiar_hm_recalcula_apu_rubros_y_total_de_todas_las_versiones() {
        ObraApi obra = ObraApi.nueva(mailbox, "h21-recalculo@ex.com");
        String apu = obraConDosRubros(obra);
        String copia = obra.duplicarVersion();

        obra.cambiarHerramientaMenor("0.2000").then().statusCode(200);

        assertDecimal("120", obra.leer("/api/v1/apus/" + apu).getString("costoTotal"));
        for (String version : new String[] {obra.presupuestoId, copia}) {
            JsonPath arbol = obra.arbol(version);
            assertDecimal("24000", arbol.getString("totalGeneral"));
            assertDecimal("24000", arbol.getString("capitulos[0].total"));
            assertDecimal("120", arbol.getString("capitulos[0].rubros[0].precioUnitario"));
            assertDecimal("12000", arbol.getString("capitulos[0].rubros[1].precioTotal"));
            assertDecimal(
                    "4000",
                    obra.leer("/api/v1/presupuestos/" + version + "/resumen").getString("porComponente.EQUIPO"));
        }
    }

    @Test
    void cambiar_hm_y_un_precio_a_la_vez_termina_con_el_total_de_ambos_cambios() throws Exception {
        ObraApi obra = ObraApi.nueva(mailbox, "h21-concurrente@ex.com");
        obraConDosRubros(obra);
        String mo = obra.leer("/api/v1/proyectos/" + obra.proyectoId + "/insumos")
                .getString("items.find { it.codigo == 'MO-1' }.id");

        try (ExecutorService hilos = Executors.newFixedThreadPool(2)) {
            for (int i = 0; i < 8; i++) {
                boolean par = i % 2 == 0;
                CountDownLatch salida = new CountDownLatch(1);
                Future<Integer> cambioHm = hilos.submit(() -> {
                    salida.await();
                    return obra.cambiarHerramientaMenor(par ? "0.2000" : "0.1000")
                            .statusCode();
                });
                Future<Integer> cambioPrecio = hilos.submit(() -> {
                    salida.await();
                    return obra.cambiarPrecio(mo, par ? "20" : "10").statusCode();
                });
                salida.countDown();
                assertEquals(200, cambioHm.get());
                assertEquals(200, cambioPrecio.get());
                // 200 u × 10 h × precio × (1 + %HM)
                assertDecimal(
                        par ? "48000" : "22000", obra.arbol(obra.presupuestoId).getString("totalGeneral"));
            }
        }
    }

    /** Mano de obra 10 × 10 × 1 en dos APU, cada uno con un rubro de cantidad 100. Devuelve el primero. */
    private static String obraConDosRubros(ObraApi obra) {
        String mo = obra.insumo("MO-1", "MANO_OBRA", "10");
        String a1 = obra.apu("A1");
        String a2 = obra.apu("A2");
        obra.fila(a1, "MANO_OBRA", mo, "10", "1");
        obra.fila(a2, "MANO_OBRA", mo, "10", "1");
        String capitulo = obra.capitulo("Obra");
        obra.rubro(capitulo, a1, "100");
        obra.rubro(capitulo, a2, "100");
        assertDecimal("21000", obra.arbol(obra.presupuestoId).getString("totalGeneral"));
        return a1;
    }

    private static void assertDecimal(String esperado, String actual) {
        assertEquals(0, new BigDecimal(esperado).compareTo(new BigDecimal(actual)), () -> esperado + " != " + actual);
    }
}
