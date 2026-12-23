package ec.uce.propuestas.apu.service;

import static org.hamcrest.Matchers.equalTo;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import ec.uce.propuestas.support.ObraApi;
import ec.uce.propuestas.usuario.auth.RecordingEnviadorCorreo;
import io.quarkus.test.junit.QuarkusTest;
import io.restassured.path.json.JsonPath;
import io.restassured.response.Response;
import jakarta.inject.Inject;
import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

/** Plan 046: un APU puede tener su propio % de herramienta menor; sin él usa el del proyecto. */
@QuarkusTest
class HerramientaMenorPorApuIT {

    @Inject
    RecordingEnviadorCorreo mailbox;

    @Test
    void el_porcentaje_propio_recalcula_el_apu_y_el_presupuesto_y_se_puede_quitar() {
        ObraApi obra = ObraApi.nueva(mailbox, "hm046a@ex.com");
        String apu = apuConManoDeObra(obra, "A1");
        obra.rubro(obra.capitulo("Obra"), apu, "2");

        cambiar(obra, apu, "0.16").statusCode(200);

        assertCostos(obra, apu, "0.16", "11.60");
        assertCifra("23.20", obra.arbol(obra.presupuestoId).getString("totalGeneral"));

        cambiar(obra, apu, "null").statusCode(200);

        JsonPath heredado = leer(obra, apu);
        assertNull(heredado.get("porcentajeHerramientaMenor"));
        assertCostos(obra, apu, "0.05", "10.50");
    }

    @Test
    void cambiar_el_del_proyecto_no_toca_al_apu_que_tiene_el_suyo() {
        ObraApi obra = ObraApi.nueva(mailbox, "hm046b@ex.com");
        String propio = apuConManoDeObra(obra, "A1");
        String heredado = apuConManoDeObra(obra, "A2");
        cambiar(obra, propio, "0.01").statusCode(200);

        obra.cambiarHerramientaMenor("0.0800").then().statusCode(200);

        assertCostos(obra, propio, "0.01", "10.10");
        assertCostos(obra, heredado, "0.08", "10.80");
    }

    @Test
    void la_copia_del_apu_y_la_version_nueva_conservan_el_porcentaje() {
        ObraApi obra = ObraApi.nueva(mailbox, "hm046c@ex.com");
        String apu = apuConManoDeObra(obra, "A1");
        obra.rubro(obra.capitulo("Obra"), apu, "2");
        cambiar(obra, apu, "0.16").statusCode(200);

        String copia = obra.req()
                .body("{}")
                .post("/api/v1/apus/" + apu + "/duplicar")
                .then()
                .statusCode(201)
                .extract()
                .path("id");
        assertCostos(obra, copia, "0.16", "11.60");

        String version = obra.duplicarVersion();
        assertCifra("23.20", obra.arbol(version).getString("totalGeneral"));
    }

    @Test
    void fuera_de_rango_o_con_mas_de_6_decimales_se_rechaza() {
        ObraApi obra = ObraApi.nueva(mailbox, "hm046d@ex.com");
        String apu = apuConManoDeObra(obra, "A1");

        cambiar(obra, apu, "0.99").statusCode(400).body("codigo", equalTo("validacion"));
        cambiar(obra, apu, "-0.01").statusCode(400);
        cambiar(obra, apu, "0.0123456").statusCode(400);

        assertCostos(obra, apu, "0.05", "10.50");
    }

    @Test
    void el_apu_de_otro_usuario_responde_404() {
        ObraApi obra = ObraApi.nueva(mailbox, "hm046e@ex.com");
        ObraApi ajena = ObraApi.nueva(mailbox, "hm046f@ex.com");

        cambiar(ajena, apuConManoDeObra(obra, "A1"), "0.10").statusCode(404);
    }

    /** Una hora a 10.00 con rendimiento 1: subtotal N = 10.00. */
    private static String apuConManoDeObra(ObraApi obra, String codigo) {
        String apu = obra.apu(codigo);
        obra.fila(apu, "MANO_OBRA", obra.insumo("MO-" + codigo, "MANO_OBRA", "10.00"), "1", "1");
        return apu;
    }

    private static io.restassured.response.ValidatableResponse cambiar(ObraApi obra, String apu, String valor) {
        Response r = obra.req().body(valor).patch("/api/v1/apus/" + apu + "/porcentaje-herramienta-menor");
        return r.then();
    }

    private static JsonPath leer(ObraApi obra, String apu) {
        return obra.leer("/api/v1/apus/" + apu);
    }

    private static void assertCostos(ObraApi obra, String apu, String hm, String costoTotal) {
        JsonPath json = leer(obra, apu);
        assertCifra(hm, json.getString("porcentajeHerramientaMenorEfectivo"));
        assertCifra(costoTotal, json.getString("costoTotal"));
    }

    private static void assertCifra(String esperado, String real) {
        assertEquals(0, new BigDecimal(esperado).compareTo(new BigDecimal(real)), esperado + " != " + real);
    }
}
