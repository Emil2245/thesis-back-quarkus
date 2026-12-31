package ec.uce.propuestas.common;

import static org.hamcrest.Matchers.equalTo;

import ec.uce.propuestas.support.ObraApi;
import ec.uce.propuestas.usuario.auth.RecordingEnviadorCorreo;
import io.quarkus.test.junit.QuarkusTest;
import io.restassured.response.Response;
import io.restassured.response.ValidatableResponse;
import jakarta.inject.Inject;
import java.util.HashMap;
import java.util.List;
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

    /** H-02: con siete decimales se calculaba con un valor y se guardaba otro. */
    @Test
    void cantidades_y_rendimientos_con_mas_de_seis_decimales() {
        ObraApi obra = ObraApi.nueva(mailbox, "h02@ex.com");
        String equipo = obra.insumo("H02-EQ", "EQUIPO", "1.00");
        String apu = obra.apu("A1");
        String cap = obra.capitulo("Cap 1");
        String detalles = "/api/v1/apus/" + apu + "/detalles";

        for (var valores : List.of(
                Map.of("cantidad", "0.3333333", "rendimiento", "1"),
                Map.of("cantidad", "1", "rendimiento", "0.3333333"))) {
            String campo = valores.get("cantidad").equals("1") ? "rendimiento" : "cantidad";
            Map<String, Object> fila = new HashMap<>(valores);
            fila.put("seccionTipo", "EQUIPO");
            fila.put("insumoId", equipo);
            sobranDecimales(obra.req().body(fila).post(detalles), campo);
            sobranDecimales(
                    obra.req()
                            .body(Map.of(
                                    "codigo", "M1", "descripcion", "Manual", "unidad", "u", "detalles", List.of(fila)))
                            .post("/api/v1/presupuestos/" + obra.presupuestoId + "/apus/completo"),
                    campo);
        }

        // Los ceros a la derecha no son decimales.
        obra.fila(apu, "EQUIPO", equipo, "0.333333000", "2.50000000");
        String detalle = obra.leer("/api/v1/apus/" + apu + "/calculo")
                .get("secciones.find { it.tipo == 'EQUIPO' }.lineas.find { !it.esHerramientaMenor }.detalleId");
        for (String campo : List.of("cantidad", "rendimiento")) {
            sobranDecimales(obra.req().body(Map.of(campo, "1.0000001")).patch(detalles + "/" + detalle), campo);
            obra.req()
                    .body(Map.of(campo, "1.00000100"))
                    .patch(detalles + "/" + detalle)
                    .then()
                    .statusCode(200);
        }

        sobranDecimales(rubro(obra, cap, apu, "10.1234567"), "cantidad");
        rubro(obra, cap, apu, "10.1234560").statusCode(201);
        String rubro = obra.arbol(obra.presupuestoId).get("capitulos[0].rubros[0].id");
        sobranDecimales(obra.cambiarCantidad(cap, rubro, "10.1234567"), "cantidad");
        obra.cambiarCantidad(cap, rubro, "12.1234560").then().statusCode(200);
    }

    private static void sobranDecimales(Response respuesta, String campo) {
        sobranDecimales(respuesta.then(), campo);
    }

    private static void sobranDecimales(ValidatableResponse respuesta, String campo) {
        respuesta
                .statusCode(400)
                .body("codigo", equalTo("validacion"))
                .body("mensaje", equalTo(campo + " admite hasta 6 decimales"));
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
