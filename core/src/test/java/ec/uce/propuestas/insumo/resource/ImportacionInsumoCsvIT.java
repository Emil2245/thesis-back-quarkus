package ec.uce.propuestas.insumo.resource;

import static io.restassured.RestAssured.given;
import static io.restassured.http.ContentType.JSON;
import static java.nio.charset.StandardCharsets.UTF_8;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.hasSize;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import ec.uce.propuestas.common.LimitesNumericos;
import ec.uce.propuestas.support.AuthSupport;
import ec.uce.propuestas.support.ColaDeBloqueos;
import ec.uce.propuestas.support.ObraApi;
import ec.uce.propuestas.usuario.auth.RecordingEnviadorCorreo;
import io.quarkus.test.junit.QuarkusTest;
import io.restassured.response.Response;
import jakarta.inject.Inject;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.Map;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Plan 022 — la importación CSV carga los cuatro tipos y actualiza precios existentes. */
@QuarkusTest
class ImportacionInsumoCsvIT {

    @Inject
    RecordingEnviadorCorreo mailbox;

    @Inject
    DataSource ds;

    @BeforeEach
    void reset() throws Exception {
        mailbox.clear();
        try (Connection con = ds.getConnection();
                Statement st = con.createStatement()) {
            st.execute("TRUNCATE TABLE apu_detalle, apu_seccion, apu, rubro, capitulo, presupuesto, "
                    + "insumo, base_insumos, parametros_proyecto, firmante, proyecto, "
                    + "token_usuario, refresh_token, usuario RESTART IDENTITY CASCADE");
        }
    }

    private static final String CSV_INICIAL = "codigo,tipo,descripcion,unidad,precio\n"
            + "M-1,MATERIAL,Cemento,kg,1.50\n"
            + "MO-1,MANO_OBRA,Peón,,3.20\n"
            + "EQ-1,EQUIPO,Mezcladora,h,25.00\n"
            + "TR-1,TRANSPORTE,Volqueta,m3,0.80\n";

    @Test
    void importa_cuatro_tipos_actualiza_precios_y_detecta_sin_cambios() throws Exception {
        String token = registrarSuperAdmin("admin-022@ex.com");
        String base = given().contentType(JSON)
                .header("Authorization", "Bearer " + token)
                .body(Map.of("nombre", "Base 022"))
                .post("/api/v1/admin/bases-centrales")
                .then()
                .statusCode(201)
                .extract()
                .path("id");

        importar(token, base, CSV_INICIAL)
                .body("creados", equalTo(4))
                .body("actualizados", equalTo(0))
                .body("sinCambios", equalTo(0))
                .body("errores", hasSize(0));
        assertEquals("MATERIAL", campo("M-1", "tipo"));
        assertEquals("MANO_OBRA", campo("MO-1", "tipo"));
        assertEquals("EQUIPO", campo("EQ-1", "tipo"));
        assertEquals("TRANSPORTE", campo("TR-1", "tipo"));
        assertEquals("h", campo("MO-1", "unidad"));

        // Re-importación sin cambios.
        importar(token, base, CSV_INICIAL)
                .body("creados", equalTo(0))
                .body("actualizados", equalTo(0))
                .body("sinCambios", equalTo(4));

        // Cambia dos precios; los demás quedan igual; un tipo en conflicto es error de fila.
        String csv2 = "codigo,tipo,descripcion,unidad,precio\n"
                + "M-1,MATERIAL,Cemento,kg,1.75\n"
                + "MO-1,MANO_OBRA,Peón,,3.20\n"
                + "EQ-1,EQUIPO,Mezcladora,h,30.00\n"
                + "TR-1,MATERIAL,Volqueta,m3,0.80\n";
        importar(token, base, csv2)
                .body("creados", equalTo(0))
                .body("actualizados", equalTo(2))
                .body("sinCambios", equalTo(1))
                .body("errores", hasSize(1))
                .body("errores[0].fila", equalTo(5))
                .body("errores[0].mensaje", equalTo("El código existe con otro tipo"));
        assertEquals("1.750000", campo("M-1", "precio_unitario"));
        assertEquals("30.000000", campo("EQ-1", "precio_unitario"));
        assertEquals("0.800000", campo("TR-1", "precio_unitario"));
        assertEquals("TRANSPORTE", campo("TR-1", "tipo"));
    }

    private io.restassured.response.ValidatableResponse importar(String token, String base, String csv) {
        return given().header("Authorization", "Bearer " + token)
                .multiPart("archivo", "insumos.csv", csv.getBytes(), "text/csv")
                .post("/api/v1/admin/bases-centrales/" + base + "/insumos/import")
                .then()
                .statusCode(200);
    }

    private String campo(String codigo, String columna) throws Exception {
        try (Connection con = ds.getConnection();
                PreparedStatement ps =
                        con.prepareStatement("SELECT " + columna + "::text FROM insumo WHERE codigo = ?")) {
            ps.setString(1, codigo);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getString(1);
            }
        }
    }

    private String registrarSuperAdmin(String email) {
        String token = AuthSupport.registrarConToken(mailbox, email);
        try (Connection con = ds.getConnection();
                PreparedStatement ps = con.prepareStatement("UPDATE usuario SET rol = 'SUPER_ADMIN' WHERE email = ?")) {
            ps.setString(1, email);
            ps.executeUpdate();
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
        Response login = given().contentType(JSON)
                .body(Map.of("email", email, "password", "Pass1234", "recordarSesion", false))
                .post("/api/v1/auth/login");
        login.then().statusCode(200);
        return login.path("accessToken");
    }

    /** La segunda fila recalcula un APU cuyo cronograma tiene un avance inválido: no se guarda ninguna. */
    @Test
    void si_el_recalculo_de_una_fila_falla_no_dice_que_importo() throws Exception {
        ObraApi obra = ObraApi.nueva(mailbox, "csv-recalculo@ex.com");
        String insumo = obra.insumo("MO-1", "MANO_OBRA", "10");
        String apu = obra.apu("A1");
        obra.fila(apu, "MANO_OBRA", insumo, "1", "1");
        obra.rubro(obra.capitulo("Obra"), apu, "1");
        obra.cronograma(2);
        try (Connection con = ds.getConnection();
                Statement st = con.createStatement()) {
            assertEquals(1, st.executeUpdate("UPDATE actividad SET avance_por_periodo = '{\"x\": 1}'"));
        }

        Response r = obra.importarInsumos("codigo,tipo,descripcion,unidad,precio\n"
                + "M-1,MATERIAL,Cemento,kg,1.50\n"
                + "MO-1,MANO_OBRA,Insumo MO-1,h,11.00\n"
                + "M-2,MATERIAL,Arena,m3,2.50\n");

        assertEquals(400, r.statusCode(), r.asString());
        assertTrue(
                r.jsonPath().getString("mensaje").startsWith("No se importó ninguna fila: la fila 3 cambia un insumo"),
                r.asString());
        assertEquals("10.000000", campo("MO-1", "precio_unitario"));
        obra.req()
                .get("/api/v1/proyectos/" + obra.proyectoId + "/insumos")
                .then()
                .statusCode(200)
                .body("total", equalTo(1));
    }

    /** El importe que no cabe es de un APU: el mensaje dice qué filas cambiaron algo y no se guarda ninguna. */
    @Test
    void si_un_importe_no_cabe_dice_que_filas_cambiaron_y_no_guarda_ninguna() throws Exception {
        ObraApi obra = ObraApi.nueva(mailbox, "csv-importe@ex.com");
        String apu = obra.apu("A1");
        obra.fila(apu, "MATERIAL", obra.insumo("M-1", "MATERIAL", "10"), "500", null);
        obra.fila(apu, "MATERIAL", obra.insumo("M-2", "MATERIAL", "10"), "1", null);

        Response r = obra.importarInsumos("codigo,tipo,descripcion,unidad,precio\n"
                + "M-2,MATERIAL,Insumo M-2,kg,12.00\n"
                + "M-3,MATERIAL,Nuevo,kg,1.00\n"
                + "M-1,MATERIAL,Insumo M-1,kg,99999999\n");

        assertEquals(400, r.statusCode(), r.asString());
        assertEquals(
                "No se importó ninguna fila: las filas 2, 4 cambian insumos y no se pudieron recalcular los APU "
                        + "que los usan. " + LimitesNumericos.MENSAJE_IMPORTE,
                r.path("mensaje"));
        assertEquals("10.000000", campo("M-1", "precio_unitario"));
        assertEquals("10.000000", campo("M-2", "precio_unitario"));
    }

    /** El archivo estaba bien: hay que pedir que se intente de nuevo, no culpar a una fila. */
    @Test
    void si_se_cruza_con_otra_operacion_pide_intentarlo_de_nuevo() throws Exception {
        ObraApi obra = ObraApi.nueva(mailbox, "csv-cruce@ex.com");
        obra.insumo("M-1", "MATERIAL", "10");
        String csv = "codigo,tipo,descripcion,unidad,precio\nM-1,MATERIAL,Insumo M-1,h,11.00\n";

        Response r = ColaDeBloqueos.interbloqueada(
                ds,
                "UPDATE insumo SET precio_unitario = 12 WHERE codigo = 'M-1'",
                "SELECT 1 FROM proyecto FOR UPDATE",
                () -> obra.importarInsumos(csv));

        assertEquals(409, r.statusCode(), r.asString());
        assertEquals("operacion-simultanea", r.path("codigo"));
        assertEquals("10.000000", campo("M-1", "precio_unitario"));
        assertEquals(1, obra.importarInsumos(csv).<Integer>path("actualizados"));
    }

    /** Las bases personales no se bloquean: otra petición puede crear el mismo código mientras se importa. */
    @Test
    void si_otra_operacion_crea_el_mismo_codigo_pide_intentarlo_de_nuevo() throws Exception {
        String token = AuthSupport.registrarConToken(mailbox, "csv-codigo@ex.com");
        String base = given().header("Authorization", "Bearer " + token)
                .contentType(JSON)
                .body(Map.of("nombre", "Mi base"))
                .post("/api/v1/bases-personales")
                .then()
                .statusCode(201)
                .extract()
                .path("id");

        // La otra operación confirma su insumo cuando la importación ya espera por el mismo código.
        Response r = ColaDeBloqueos.interbloqueada(
                ds,
                "INSERT INTO insumo (base_id, codigo, tipo, descripcion, unidad, precio_unitario) "
                        + "SELECT id, 'M-1', 'MATERIAL', 'De otra petición', 'kg', 5 FROM base_insumos "
                        + "WHERE public_id = '" + base + "'",
                "COMMIT",
                () -> given().header("Authorization", "Bearer " + token)
                        .multiPart("archivo", "insumos.csv", CSV_INICIAL.getBytes(UTF_8), "text/csv")
                        .post("/api/v1/bases-personales/" + base + "/insumos/importar"));

        assertEquals(409, r.statusCode(), r.asString());
        assertEquals("operacion-simultanea", r.path("codigo"));
    }

    /** Un archivo ilegible es culpa del archivo: 400 con el motivo, nunca 500, en las tres rutas de importación. */
    @Test
    void archivo_invalido_da_400_con_el_motivo() {
        String token = registrarSuperAdmin("admin-csv@ex.com");
        String central = crear(token, "/admin/bases-centrales", Map.of("nombre", "Base CSV"));
        String personal = crear(token, "/bases-personales", Map.of("nombre", "Personal CSV"));
        String proyecto = crear(
                token,
                "/proyectos",
                Map.of(
                        "nombreProyecto", "P",
                        "anio", 2026,
                        "plazoEjecucion", 6,
                        "plazoUnidad", "MES",
                        "direccionInstitucional", "GAD"));
        Map<byte[], String> casos = new java.util.LinkedHashMap<>();
        casos.put(new byte[0], "El archivo está vacío");
        casos.put("codigo,descripcion,unidad,precio\n".getBytes(UTF_8), "El archivo no contiene filas de datos");
        casos.put("a,b\n1,2\n".getBytes(UTF_8), "falta la columna 'codigo'");
        casos.put(
                "codigo,descripcion,unidad,precio\nM-1,\"sin cerrar,kg,1\n".getBytes(UTF_8),
                "El archivo no es un CSV válido");
        casos.put(
                "codigo,descripcion,tipo,precio\nMO-1,Peón,MO,3\n"
                        .getBytes(java.nio.charset.StandardCharsets.ISO_8859_1),
                "El archivo no está en UTF-8");

        for (String ruta : java.util.List.of(
                "/admin/bases-centrales/" + central + "/insumos/import",
                "/admin/bases-centrales/" + central + "/insumos/import?soloValidar=true",
                "/bases-personales/" + personal + "/insumos/importar",
                "/proyectos/" + proyecto + "/insumos/importar")) {
            casos.forEach((csv, motivo) -> given().header("Authorization", "Bearer " + token)
                    .multiPart("archivo", "insumos.csv", csv, "text/csv")
                    .post("/api/v1" + ruta)
                    .then()
                    .statusCode(400)
                    .body("codigo", equalTo("validacion"))
                    .body("mensaje", org.hamcrest.Matchers.containsString(motivo)));
            given().header("Authorization", "Bearer " + token)
                    .multiPart("tipo", "MATERIAL")
                    .post("/api/v1" + ruta)
                    .then()
                    .statusCode(400)
                    .body("codigo", equalTo("validacion"))
                    .body("mensaje", equalTo("Archivo CSV requerido"));
        }
    }

    /** Lo que no cabe en la columna es un error de su fila; el resto del archivo se importa. */
    @Test
    void codigo_o_precio_que_no_caben_son_error_de_fila() {
        String token = registrarSuperAdmin("admin-largo@ex.com");
        String base = crear(token, "/admin/bases-centrales", Map.of("nombre", "Base largo"));
        importar(
                        token,
                        base,
                        "codigo,descripcion,unidad,precio\n" + "X".repeat(51) + ",Largo,kg,1\n"
                                + "M-1,Caro,kg,123456789\nM-2,Arena,m3,5\n")
                .body("creados", equalTo(1))
                .body("errores", hasSize(2))
                .body("errores[0].campo", equalTo("codigo"))
                .body("errores[1].campo", equalTo("precio"));
    }

    private String crear(String token, String ruta, Map<String, Object> cuerpo) {
        return given().contentType(JSON)
                .header("Authorization", "Bearer " + token)
                .body(cuerpo)
                .post("/api/v1" + ruta)
                .then()
                .statusCode(201)
                .extract()
                .path("id");
    }
}
