package ec.uce.propuestas.common;

import static org.hamcrest.Matchers.equalTo;

import ec.uce.propuestas.support.ObraApi;
import ec.uce.propuestas.usuario.auth.RecordingEnviadorCorreo;
import io.quarkus.test.junit.QuarkusTest;
import io.restassured.response.ValidatableResponse;
import jakarta.inject.Inject;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** H-2.3 — un número que no cabe en su columna responde 400 con el límite, no 500. */
@QuarkusTest
class LimitesNumericosIT {

    @Inject
    RecordingEnviadorCorreo mailbox;

    @Test
    void cantidad_de_rubro() {
        ObraApi obra = ObraApi.nueva(mailbox, "h23a@ex.com");
        String apu = apuConMaterial(obra, "1.00");
        String cap = obra.capitulo("Cap 1");

        rubro(obra, cap, apu, "1000000")
                .statusCode(400)
                .body("codigo", equalTo("validacion"))
                .body("mensaje", equalTo(LimitesNumericos.MENSAJE_CANTIDAD));
        rubro(obra, cap, apu, "999999.999999").statusCode(201);
    }

    @Test
    void cantidad_y_rendimiento_de_una_fila() {
        ObraApi obra = ObraApi.nueva(mailbox, "h23b@ex.com");
        String equipo = obra.insumo("H23-EQ", "EQUIPO", "1.00");
        String apu = obra.apu("A1");
        Map<String, Object> fila =
                Map.of("seccionTipo", "EQUIPO", "insumoId", equipo, "cantidad", "1", "rendimiento", "10000");

        obra.req()
                .body(fila)
                .post("/api/v1/apus/" + apu + "/detalles")
                .then()
                .statusCode(400)
                .body("mensaje", equalTo(LimitesNumericos.MENSAJE_RENDIMIENTO));

        obra.fila(apu, "EQUIPO", equipo, "1", "1");
        String detalle = obra.leer("/api/v1/apus/" + apu + "/calculo")
                .get("secciones.find { it.tipo == 'EQUIPO' }.lineas.find { !it.esHerramientaMenor }.detalleId");
        obra.req()
                .body(Map.of("cantidad", "1000000"))
                .patch("/api/v1/apus/" + apu + "/detalles/" + detalle)
                .then()
                .statusCode(400)
                .body("mensaje", equalTo(LimitesNumericos.MENSAJE_CANTIDAD));
    }

    @Test
    void total_calculado_que_no_cabe() {
        ObraApi obra = ObraApi.nueva(mailbox, "h23c@ex.com");
        String apu = apuConMaterial(obra, "10000.00");
        String cap = obra.capitulo("Cap 1");

        rubro(obra, cap, apu, "999999")
                .statusCode(400)
                .body("codigo", equalTo("validacion"))
                .body("mensaje", equalTo(LimitesNumericos.MENSAJE_IMPORTE));
        // No quedó nada a medias: el mismo APU sigue libre.
        rubro(obra, cap, apu, "10").statusCode(201);
    }

    private static String apuConMaterial(ObraApi obra, String precio) {
        String apu = obra.apu("A1");
        obra.fila(apu, "MATERIAL", obra.insumo("H23-MAT", "MATERIAL", precio), "1", null);
        return apu;
    }

    private static ValidatableResponse rubro(ObraApi obra, String cap, String apu, String cantidad) {
        return obra.req()
                .body(Map.of("apuId", apu, "cantidad", cantidad))
                .post("/api/v1/presupuestos/" + obra.presupuestoId + "/capitulos/" + cap + "/rubros")
                .then();
    }
}
