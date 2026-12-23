package ec.uce.propuestas.apu.service;

import static org.hamcrest.Matchers.comparesEqualTo;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.assertEquals;

import ec.uce.propuestas.support.ObraApi;
import ec.uce.propuestas.usuario.auth.RecordingEnviadorCorreo;
import io.quarkus.test.junit.QuarkusTest;
import io.restassured.config.JsonConfig;
import io.restassured.config.RestAssuredConfig;
import io.restassured.path.json.JsonPath;
import io.restassured.path.json.config.JsonPathConfig;
import io.restassured.response.ValidatableResponse;
import jakarta.inject.Inject;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;

/** H-5.3 — un insumo central no toma en silencio el precio que el proyecto ya tiene para ese código. */
@QuarkusTest
class InsumoPrecioDistintoIT {

    private static final RestAssuredConfig DECIMALES = RestAssuredConfig.config()
            .jsonConfig(JsonConfig.jsonConfig().numberReturnType(JsonPathConfig.NumberReturnType.BIG_DECIMAL));

    @Inject
    RecordingEnviadorCorreo mailbox;

    @Inject
    DataSource ds;

    @Test
    void sin_elegir_precio_responde_409_con_los_dos_y_no_agrega_la_fila() throws Exception {
        ObraApi obra = ObraApi.nueva(mailbox, "h53a@ex.com");
        obra.insumo("H53-A", "MATERIAL", "0.01");
        String central = central("H53-A", "kg", "0.59");
        String apu = obra.apu("A1");

        agregar(obra, apu, central, null)
                .statusCode(409)
                .body("codigo", equalTo("insumo-precio-distinto"))
                .body("detalles.precioProyecto", comparesEqualTo(new BigDecimal("0.01")))
                .body("detalles.precioElegido", comparesEqualTo(new BigDecimal("0.59")));

        assertEquals(0, filasDeMaterial(obra, apu).size());
    }

    @Test
    void el_usuario_puede_usar_el_precio_del_proyecto() throws Exception {
        ObraApi obra = ObraApi.nueva(mailbox, "h53b@ex.com");
        obra.insumo("H53-B", "MATERIAL", "0.01");
        String apu = obra.apu("A1");

        agregar(obra, apu, central("H53-B", "kg", "0.59"), "PROYECTO").statusCode(201);

        assertCosto(obra, apu, "0.01");
    }

    @Test
    void el_usuario_puede_usar_el_elegido_sin_cambiar_el_del_proyecto() throws Exception {
        ObraApi obra = ObraApi.nueva(mailbox, "h53c@ex.com");
        String propio = obra.insumo("H53-C", "MATERIAL", "0.01");
        String otroApu = obra.apu("A0");
        obra.fila(otroApu, "MATERIAL", propio, "1", null);
        String apu = obra.apu("A1");

        agregar(obra, apu, central("H53-C", "kg", "0.594321"), "ELEGIDO").statusCode(201);

        // 1 × 0.594321, con el costo de la fila a 2 decimales
        assertCosto(obra, apu, "0.59");
        assertCosto(obra, otroApu, "0.01");
    }

    /** Plan 053: con otra unidad es otro insumo; antes solo dejaba usar el del proyecto. */
    @Test
    void con_otra_unidad_se_copia_el_elegido_con_un_codigo_derivado() throws Exception {
        ObraApi obra = ObraApi.nueva(mailbox, "h53d@ex.com");
        obra.insumo("H53-D", "MATERIAL", "0.01");
        String apu = obra.apu("A1");

        agregar(obra, apu, central("H53-D", "saco", "7.50"), null).statusCode(201);

        assertCosto(obra, apu, "7.50");
        assertEquals(List.of("H53-D|kg|0.010000", "H53-D (2)|saco|7.500000"), insumosDe(obra));
    }

    /** Plan 053: el código ya es de otro insumo. No se sustituye ni se pregunta por el precio de ese otro. */
    @Test
    void elegir_un_insumo_cuyo_codigo_ya_es_de_otro_copia_el_elegido() throws Exception {
        ObraApi obra = ObraApi.nueva(mailbox, "h53h@ex.com");
        obra.insumo("H53-H", "TRANSPORTE", "31.80");
        String central = central("H53-H", "kg", "0.59");
        String apu = obra.apu("A1");

        obra.req()
                .get("/api/v1/proyectos/" + obra.proyectoId + "/insumos/selector?soloCentrales=true&q=H53-H")
                .then()
                .statusCode(200)
                .body("items", hasSize(1))
                .body("items[0].enProyecto", nullValue());
        agregar(obra, apu, central, null).statusCode(201);
        agregar(obra, apu, central, null).statusCode(201);

        // La segunda vez se reutiliza la copia: no aparece un «(3)».
        assertCosto(obra, apu, "1.18");
        assertEquals(List.of("H53-H|h|31.800000", "H53-H (2)|kg|0.590000"), insumosDe(obra));

        // La copia es el mismo insumo: si cambia su precio en el proyecto, vuelve a preguntar.
        cambiarPrecioDeLaCopia(obra, "H53-H (2)", "0.80");
        obra.req()
                .config(DECIMALES)
                .get("/api/v1/proyectos/" + obra.proyectoId + "/insumos/selector?soloCentrales=true&q=H53-H")
                .then()
                .body("items[0].enProyecto.precioUnitario", comparesEqualTo(new BigDecimal("0.80")));
        agregar(obra, apu, central, null)
                .statusCode(409)
                .body("codigo", equalTo("insumo-precio-distinto"))
                .body("detalles.codigo", equalTo("H53-H (2)"));
    }

    @Test
    void sin_diferencia_o_sin_ese_codigo_no_pregunta() throws Exception {
        ObraApi obra = ObraApi.nueva(mailbox, "h53e@ex.com");
        String central = central("H53-E", "kg", "0.59");
        String apu = obra.apu("A1");

        agregar(obra, apu, central, null).statusCode(201);
        agregar(obra, apu, central, null).statusCode(201);

        assertCosto(obra, apu, "1.18");
    }

    @Test
    void crear_el_apu_completo_aplica_la_misma_regla() throws Exception {
        ObraApi obra = ObraApi.nueva(mailbox, "h53f@ex.com");
        obra.insumo("H53-F", "MATERIAL", "0.01");
        obra.capitulo("Cap 1");
        String central = central("H53-F", "kg", "0.59");

        completo(obra, central, null).statusCode(409).body("codigo", equalTo("insumo-precio-distinto"));
        String apu =
                completo(obra, central, "ELEGIDO").statusCode(201).extract().path("apu.id");

        assertCosto(obra, apu, "0.59");
    }

    @Test
    void el_selector_muestra_lo_que_el_proyecto_ya_tiene() throws Exception {
        ObraApi obra = ObraApi.nueva(mailbox, "h53g@ex.com");
        obra.insumo("H53-G", "MATERIAL", "0.01");
        central("H53-G", "kg", "0.59");
        central("H53-GG", "kg", "0.70");

        obra.req()
                .config(DECIMALES)
                .get("/api/v1/proyectos/" + obra.proyectoId + "/insumos/selector?soloCentrales=true&q=H53-G")
                .then()
                .statusCode(200)
                .body("items", hasSize(2))
                .body("items[0].enProyecto.precioUnitario", comparesEqualTo(new BigDecimal("0.01")))
                .body("items[0].enProyecto.unidad", equalTo("kg"))
                .body("items[1].enProyecto", nullValue());
    }

    private static ValidatableResponse agregar(ObraApi obra, String apu, String insumo, String usarPrecio) {
        return obra.req()
                .config(DECIMALES)
                .body(fila(insumo, usarPrecio))
                .post("/api/v1/apus/" + apu + "/detalles")
                .then();
    }

    private static ValidatableResponse completo(ObraApi obra, String insumo, String usarPrecio) {
        return obra.req()
                .body(Map.of(
                        "codigo", "C1",
                        "descripcion", "APU completo",
                        "unidad", "u",
                        "detalles", List.of(fila(insumo, usarPrecio))))
                .post("/api/v1/presupuestos/" + obra.presupuestoId + "/apus/completo")
                .then();
    }

    private static Map<String, Object> fila(String insumo, String usarPrecio) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("seccionTipo", "MATERIAL");
        body.put("insumoId", insumo);
        body.put("cantidad", "1");
        if (usarPrecio != null) body.put("usarPrecio", usarPrecio);
        return body;
    }

    private static List<Object> filasDeMaterial(ObraApi obra, String apu) {
        return obra.leer("/api/v1/apus/" + apu + "/calculo").getList("secciones.find { it.tipo == 'MATERIAL' }.lineas");
    }

    private static void assertCosto(ObraApi obra, String apu, String esperado) {
        JsonPath calculo = obra.leer("/api/v1/apus/" + apu + "/calculo");
        Object subtotal = calculo.get("secciones.find { it.tipo == 'MATERIAL' }.subtotal");
        assertEquals(
                0, new BigDecimal(subtotal.toString()).compareTo(new BigDecimal(esperado)), "subtotal " + subtotal);
    }

    private List<String> insumosDe(ObraApi obra) throws Exception {
        try (Connection con = ds.getConnection();
                PreparedStatement ps = con.prepareStatement("""
                        SELECT concat_ws('|', i.codigo, i.unidad, i.precio_unitario) FROM insumo i
                        JOIN base_insumos b ON b.id = i.base_id JOIN proyecto y ON y.id = b.proyecto_id
                        WHERE y.public_id = ? ORDER BY i.id
                        """)) {
            ps.setObject(1, UUID.fromString(obra.proyectoId));
            try (ResultSet rs = ps.executeQuery()) {
                List<String> filas = new ArrayList<>();
                while (rs.next()) filas.add(rs.getString(1));
                return filas;
            }
        }
    }

    private void cambiarPrecioDeLaCopia(ObraApi obra, String codigo, String precio) throws Exception {
        try (Connection con = ds.getConnection();
                PreparedStatement ps = con.prepareStatement("""
                        UPDATE insumo SET precio_unitario = ? WHERE codigo = ? AND base_id IN
                        (SELECT b.id FROM base_insumos b JOIN proyecto y ON y.id = b.proyecto_id
                         WHERE y.public_id = ?)
                        """)) {
            ps.setBigDecimal(1, new BigDecimal(precio));
            ps.setString(2, codigo);
            ps.setObject(3, UUID.fromString(obra.proyectoId));
            assertEquals(1, ps.executeUpdate());
        }
    }

    private String central(String codigo, String unidad, String precio) throws Exception {
        try (Connection con = ds.getConnection();
                PreparedStatement ps = con.prepareStatement("""
                        WITH b AS (INSERT INTO base_insumos (nombre, tipo, archivada)
                                   VALUES ('Central de prueba', 'CENTRAL', FALSE) RETURNING id)
                        INSERT INTO insumo (base_id, codigo, tipo, descripcion, unidad, precio_unitario)
                        SELECT id, ?, 'MATERIAL', ?, ?, ? FROM b RETURNING public_id
                        """)) {
            ps.setString(1, codigo);
            // El mismo nombre que le pone ObraApi al del proyecto, con otra escritura.
            ps.setString(2, "INSUMO  " + codigo);
            ps.setString(3, unidad);
            ps.setBigDecimal(4, new BigDecimal(precio));
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getObject(1, UUID.class).toString();
            }
        }
    }
}
