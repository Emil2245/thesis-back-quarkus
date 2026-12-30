package ec.uce.propuestas.cronograma;

import static org.hamcrest.Matchers.equalTo;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import ec.uce.propuestas.support.ObraApi;
import ec.uce.propuestas.usuario.auth.RecordingEnviadorCorreo;
import io.quarkus.test.junit.QuarkusTest;
import io.restassured.response.ValidatableResponse;
import jakarta.inject.Inject;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** H-04 — un avance desmedido en un rubro que casi no pesa no impide seguir editando el presupuesto. */
@QuarkusTest
class AvanceDesmedidoIT {

    @Inject
    RecordingEnviadorCorreo mailbox;

    private ObraApi obra;
    private String capitulo;
    private String cronograma;

    @Test
    void el_presupuesto_se_puede_editar_leer_y_corregir() {
        obra = ObraApi.nueva(mailbox, "desmedido-" + UUID.randomUUID() + "@ex.com");
        capitulo = obra.capitulo("Obra");
        rubro("GRANDE", "99000000.00", "1");
        rubro("CHICO", "0.01", "1.1");
        cronograma = obra.cronograma(3);
        assertEquals("0.00000001", chico().get("pesoPonderado"));

        programar(Map.of(
                        "operacion",
                        "REEMPLAZAR_AVANCES",
                        "avancePorPeriodo",
                        Map.of("1", "999999.00000000", "2", "999999.00000000")))
                .statusCode(200);

        // El primero desbordaba; los siguientes parten de avances que ya pasan de un millón.
        for (String cantidad : List.of("0.000001", "0.000002", "0.000001")) {
            cambiarGrande(cantidad);
            assertTrue(avance("1").compareTo(new BigDecimal("1000000")) > 0);
            leerVistas();
        }
        programar(Map.of("operacion", "MOVER_SEGMENTO", "inicio", 1, "fin", 2, "delta", 1))
                .statusCode(200);
        programar(Map.of(
                        "operacion", "REDIMENSIONAR_SEGMENTO",
                        "inicio", 2,
                        "fin", 3,
                        "nuevoInicio", 1,
                        "nuevoFin", 1))
                .statusCode(200);
        leerVistas();
        cambiarGrande("0.000003");

        programar(Map.of("operacion", "DISTRIBUIR_UNIFORME", "periodos", List.of(1, 2, 3)))
                .statusCode(200);
        assertEquals("0.00000000", chico().get("desviacion"));
    }

    @Test
    void una_peticion_no_puede_escribir_un_avance_de_un_millon() {
        obra = ObraApi.nueva(mailbox, "desmedido-" + UUID.randomUUID() + "@ex.com");
        capitulo = obra.capitulo("Obra");
        rubro("CHICO", "1.00", "1");
        cronograma = obra.cronograma(3);
        for (String avance : List.of("1000000", "1E999999999")) {
            programar(Map.of("operacion", "REEMPLAZAR_AVANCES", "avancePorPeriodo", Map.of("1", avance)))
                    .statusCode(400)
                    .body("codigo", equalTo("validacion"));
        }
    }

    private void rubro(String codigo, String precio, String cantidad) {
        String apu = obra.apu(codigo);
        obra.fila(apu, "MATERIAL", obra.insumo("I-" + codigo, "MATERIAL", precio), "1", null);
        obra.rubro(capitulo, apu, cantidad);
    }

    private void cambiarGrande(String cantidad) {
        String id = obra.arbol(obra.presupuestoId).getString("capitulos[0].rubros.find { it.codigo == 'GRANDE' }.id");
        obra.cambiarCantidad(capitulo, id, cantidad).then().statusCode(200);
    }

    private ValidatableResponse programar(Map<String, Object> cuerpo) {
        return obra.req()
                .body(cuerpo)
                .patch("/api/v1/cronogramas/" + cronograma + "/actividades/" + chico().get("id"))
                .then();
    }

    private Map<String, Object> chico() {
        return obra.leer("/api/v1/presupuestos/" + obra.presupuestoId + "/cronograma")
                .getMap("actividades.find { it.codigo == 'CHICO' }");
    }

    private BigDecimal avance(String periodo) {
        return new BigDecimal(
                ((Map<?, ?>) chico().get("avancePorPeriodo")).get(periodo).toString());
    }

    private void leerVistas() {
        obra.req().get("/api/v1/cronogramas/" + cronograma + "/vistas").then().statusCode(200);
        obra.req()
                .get("/api/v1/documentos/cronograma/" + obra.presupuestoId + "/preflight?formato=xlsx")
                .then()
                .statusCode(200);
    }
}
