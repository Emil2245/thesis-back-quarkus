package ec.uce.propuestas.apu.service;

import static org.hamcrest.Matchers.equalTo;

import ec.uce.propuestas.support.ObraApi;
import ec.uce.propuestas.usuario.auth.RecordingEnviadorCorreo;
import io.quarkus.test.junit.QuarkusTest;
import io.restassured.response.ValidatableResponse;
import jakarta.inject.Inject;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** H-2.2 — el código automático de un APU nunca repite uno que ya existe. */
@QuarkusTest
class ApuCodigoAutomaticoIT {

    @Inject
    RecordingEnviadorCorreo mailbox;

    @Test
    void despues_de_borrar_un_apu_el_siguiente_codigo_esta_libre() {
        ObraApi obra = ObraApi.nueva(mailbox, "h22@ex.com");
        String primero = crearSinCodigo(obra)
                .body("codigo", equalTo("APU-001"))
                .extract()
                .path("id");
        crearSinCodigo(obra).body("codigo", equalTo("APU-002"));
        crearSinCodigo(obra).body("codigo", equalTo("APU-003"));

        obra.req().delete("/api/v1/apus/" + primero).then().statusCode(204);

        crearSinCodigo(obra).body("codigo", equalTo("APU-004"));
    }

    private static ValidatableResponse crearSinCodigo(ObraApi obra) {
        return obra.req()
                .body(Map.of("descripcion", "APU", "unidad", "u"))
                .post("/api/v1/presupuestos/" + obra.presupuestoId + "/apus")
                .then()
                .statusCode(201);
    }
}
