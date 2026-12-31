package ec.uce.propuestas.proyecto.resource;

import static io.restassured.RestAssured.given;
import static io.restassured.http.ContentType.JSON;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.matchesPattern;
import static org.junit.jupiter.api.Assertions.assertEquals;

import ec.uce.propuestas.proyecto.entity.Proyecto;
import ec.uce.propuestas.proyecto.repository.ProyectoRepository;
import ec.uce.propuestas.support.AuthSupport;
import ec.uce.propuestas.support.ColaDeBloqueos;
import ec.uce.propuestas.usuario.auth.RecordingEnviadorCorreo;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.junit.QuarkusTest;
import io.restassured.response.Response;
import jakarta.inject.Inject;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Plan 07 — los path params de {@code /proyectos/*} son UUIDv7 (identidad externa
 * inmutable). El id del JSON es el {@code publicId} UUIDv7, nunca el {@code BIGINT}
 * interno. UUID mal formado → 400 validacion. Recurso ajeno → 404 no-encontrado.
 */
@QuarkusTest
class ProyectoResourceIT {

    private static final String UUID_V7 =
            "^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-7[0-9a-fA-F]{3}-[89abAB][0-9a-fA-F]{3}-[0-9a-fA-F]{12}$";

    /** UUIDv7 inexistente pero bien formado — usado para verificar 404 de la capa de owner. */
    private static final String UUID_INEXISTENTE_V7 = "0192f6c4-7c8a-7000-8000-000000000000";

    /** UUIDv4 (no v7) bien formado — usado para verificar la frontera de validación 400. */
    private static final String UUID_NO_V7 = "550e8400-e29b-41d4-a716-446655440000";

    @Inject
    ProyectoRepository proyectoRepository;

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

    private String crearProyecto(String token, String nombre) {
        return given().contentType(JSON)
                .header("Authorization", "Bearer " + token)
                .body(Map.of(
                        "nombreProyecto",
                        nombre,
                        "codigo",
                        "P-2026-01",
                        "anio",
                        (short) 2026,
                        "plazoEjecucion",
                        (short) 6,
                        "plazoUnidad",
                        "MES",
                        "direccionInstitucional",
                        "GAD Municipal"))
                .when()
                .post("/api/v1/proyectos")
                .then()
                .statusCode(201)
                .extract()
                .path("id");
    }

    @Test
    void TC_P07_crear_devuelve_id_uuidv7_y_listar_propios() {
        String token = AuthSupport.registrarConToken(mailbox, "titular@ex.com");
        String id = crearProyecto(token, "Puente Tulcán");

        // El id del JSON es un UUIDv7 (no publicId, no BIGINT).
        org.junit.jupiter.api.Assertions.assertTrue(
                id.matches(UUID_V7), "El id del response debe ser un UUIDv7: " + id);

        given().header("Authorization", "Bearer " + token)
                .when()
                .get("/api/v1/proyectos")
                .then()
                .statusCode(200)
                .body("items[0].id", equalTo(id))
                .body("items[0].nombreProyecto", equalTo("Puente Tulcán"))
                .body("items[0].estado", equalTo("BORRADOR"))
                .body("items[0].id", matchesPattern(UUID_V7));
    }

    /**
     * Plan 021 — TC-P06-01 extendido: al crear un proyecto debe existir
     * exactamente una fila {@code presupuesto(version=1, es_vigente=TRUE)}
     * con {@code public_id} UUIDv7 (auto-create en la misma transacción).
     * El listado de versiones de ese proyecto expone la versión recién
     * creada con {@code esVigente=true} y {@code totalGeneral="0.000000"}.
     */
    @Test
    void TC_P21_auto_create_v1_vigente_en_crear_proyecto() throws Exception {
        String token = AuthSupport.registrarConToken(mailbox, "p21-auto@ex.com");
        String proyectoId = crearProyecto(token, "Auto-create P21");

        // El listado de versiones del proyecto debe devolver exactamente 1 vigente v1.
        given().header("Authorization", "Bearer " + token)
                .when()
                .get("/api/v1/proyectos/" + proyectoId + "/presupuestos")
                .then()
                .statusCode(200)
                .body("size()", is(1))
                .body("[0].version", is(1))
                .body("[0].esVigente", is(true))
                .body("[0].totalGeneral", equalTo("0.000000"))
                .body("[0].presupuestoId", matchesPattern(UUID_V7));

        // Lectura directa de BD: la fila existe con los flags contract correctos.
        try (Connection con = ds.getConnection();
                PreparedStatement ps =
                        con.prepareStatement("SELECT version, es_vigente, origen_id, total FROM presupuesto "
                                + "WHERE proyecto_id = (SELECT id FROM proyecto WHERE public_id = ?)")) {
            ps.setObject(1, java.util.UUID.fromString(proyectoId));
            try (ResultSet rs = ps.executeQuery()) {
                org.junit.jupiter.api.Assertions.assertTrue(rs.next(), "Debe existir la fila presupuesto");
                org.junit.jupiter.api.Assertions.assertEquals((short) 1, rs.getShort(1));
                org.junit.jupiter.api.Assertions.assertTrue(rs.getBoolean(2));
                rs.getLong(3); // origen_id (puede ser 0 si es NULL en BD)
                org.junit.jupiter.api.Assertions.assertEquals(
                        0, rs.getBigDecimal(4).compareTo(java.math.BigDecimal.ZERO));
                org.junit.jupiter.api.Assertions.assertFalse(rs.next(), "No debe existir una segunda fila presupuesto");
            }
        }
    }

    @Test
    void TC_P07_lista_no_expone_proyectos_ajenos() {
        String titulo = AuthSupport.registrarConToken(mailbox, "titular2@ex.com");
        crearProyecto(titulo, "Vulcano");

        String intruso = AuthSupport.registrarConToken(mailbox, "intruso@ex.com");
        given().header("Authorization", "Bearer " + intruso)
                .when()
                .get("/api/v1/proyectos")
                .then()
                .statusCode(200)
                .body("items.size()", is(0));
    }

    @Test
    void TC_P07_acceso_proyecto_ajeno_con_uuidv7_devuelve_404() {
        String titular = AuthSupport.registrarConToken(mailbox, "titular2@ex.com");
        String id = crearProyecto(titular, "SoloDueño");

        String intruso = AuthSupport.registrarConToken(mailbox, "intruso2@ex.com");
        given().header("Authorization", "Bearer " + intruso)
                .when()
                .get("/api/v1/proyectos/" + id)
                .then()
                .statusCode(404)
                .body("codigo", equalTo("no-encontrado"));
    }

    @Test
    void TC_P07_parametros_sistema_lectura() {
        String token = AuthSupport.registrarConToken(mailbox, "sistema@ex.com");
        given().header("Authorization", "Bearer " + token)
                .when()
                .get("/api/v1/proyectos/parametros-sistema")
                .then()
                .statusCode(200)
                .body("iva", equalTo(0.1500f));
    }

    @Test
    void TC_P07_path_uuid_v4_no_v7_devuelve_400_validacion() {
        String token = AuthSupport.registrarConToken(mailbox, "wu07v4@ex.com");

        given().header("Authorization", "Bearer " + token)
                .when()
                .get("/api/v1/proyectos/" + UUID_NO_V7)
                .then()
                .statusCode(400)
                .body("codigo", equalTo("validacion"));
    }

    @Test
    void TC_P07_path_uuid_malformado_devuelve_400_validacion() {
        String token = AuthSupport.registrarConToken(mailbox, "wu07mal@ex.com");

        given().header("Authorization", "Bearer " + token)
                .when()
                .get("/api/v1/proyectos/esto-no-es-un-uuid")
                .then()
                .statusCode(400)
                .body("codigo", equalTo("validacion"));

        given().header("Authorization", "Bearer " + token)
                .contentType(JSON)
                .body(Map.of("nombreProyecto", "X", "anio", (short) 2026, "direccionInstitucional", "X"))
                .when()
                .put("/api/v1/proyectos/basura")
                .then()
                .statusCode(400)
                .body("codigo", equalTo("validacion"));
    }

    @Test
    void TC_P07_path_uuid_v7_inexistente_devuelve_404_no_encontrado() {
        String token = AuthSupport.registrarConToken(mailbox, "wu07nf@ex.com");

        given().header("Authorization", "Bearer " + token)
                .when()
                .get("/api/v1/proyectos/" + UUID_INEXISTENTE_V7)
                .then()
                .statusCode(404)
                .body("codigo", equalTo("no-encontrado"));
    }

    /** Borrar un proyecto con todo su contenido no puede chocar con las FK RESTRICT ni tocar otros datos. */
    @Test
    void eliminar_proyecto_completo_borra_solo_lo_suyo() throws Exception {
        String token = AuthSupport.registrarConToken(mailbox, "borrar@ex.com");
        String proyectoA = crearProyecto(token, "A");
        String proyectoB = crearProyecto(token, "B");
        poblar(token, proyectoA);
        poblar(token, proyectoB);
        ejecutar("INSERT INTO base_insumos (nombre, tipo) VALUES ('Central borrado', 'CENTRAL')");
        ejecutar("INSERT INTO insumo (base_id, codigo, tipo, descripcion, unidad, precio_unitario) "
                + "SELECT id, 'C-1', 'MATERIAL', 'Cemento central', 'kg', 1 FROM base_insumos WHERE tipo = 'CENTRAL'");
        Map<String, Long> antes = conteos();

        given().header("Authorization", "Bearer " + token)
                .when()
                .delete("/api/v1/proyectos/" + proyectoA)
                .then()
                .statusCode(204);

        // Los dos proyectos tenían el mismo contenido: queda exactamente la mitad.
        Map<String, Long> despues = conteos();
        antes.forEach((tabla, n) -> {
            org.junit.jupiter.api.Assertions.assertTrue(n > 0 && n % 2 == 0, tabla + " debe estar poblada: " + n);
            org.junit.jupiter.api.Assertions.assertEquals(n / 2, despues.get(tabla), tabla);
        });
        org.junit.jupiter.api.Assertions.assertEquals(
                1L,
                contar("SELECT count(*) FROM insumo i JOIN base_insumos b ON b.id = i.base_id "
                        + "WHERE b.tipo = 'CENTRAL'"));
        org.junit.jupiter.api.Assertions.assertEquals(
                1L,
                contar("SELECT count(*) FROM log_actividad WHERE evento = 'proyecto.eliminado' "
                        + "AND entidad_public_id = '" + proyectoA + "'"));
        given().header("Authorization", "Bearer " + token)
                .when()
                .get("/api/v1/proyectos/" + proyectoA)
                .then()
                .statusCode(404);
        given().header("Authorization", "Bearer " + token)
                .when()
                .delete("/api/v1/proyectos/" + proyectoB)
                .then()
                .statusCode(204);
    }

    private static final java.util.List<String> TABLAS_DEL_PROYECTO = java.util.List.of(
            "proyecto",
            "parametros_proyecto",
            "firmante",
            "base_insumos WHERE tipo = 'PROYECTO'",
            "insumo WHERE codigo <> 'C-1'",
            "presupuesto",
            "capitulo",
            "rubro",
            "apu",
            "apu_seccion",
            "apu_detalle",
            "cronograma",
            "actividad");

    private Map<String, Long> conteos() throws Exception {
        Map<String, Long> n = new java.util.LinkedHashMap<>();
        for (String tabla : TABLAS_DEL_PROYECTO) {
            n.put(tabla, contar("SELECT count(*) FROM " + tabla));
        }
        return n;
    }

    /** Insumo propio, APU con fila, capítulo, rubro, cronograma, firmante y una segunda versión. */
    private void poblar(String token, String proyectoId) throws Exception {
        String insumo = crear(
                token,
                "/proyectos/" + proyectoId + "/insumos",
                Map.of(
                        "codigo", "M-1",
                        "tipo", "MATERIAL",
                        "descripcion", "Arena",
                        "unidad", "m3",
                        "precioUnitario", 10),
                "id");
        String v1 = given().header("Authorization", "Bearer " + token)
                .get("/api/v1/proyectos/" + proyectoId + "/presupuestos")
                .path("[0].presupuestoId");
        String apu = crear(
                token,
                "/presupuestos/" + v1 + "/apus",
                Map.of("codigo", "A-1", "descripcion", "Excavación", "unidad", "m3"),
                "id");
        crear(
                token,
                "/apus/" + apu + "/detalles",
                Map.of("seccionTipo", "MATERIAL", "insumoId", insumo, "cantidad", 2),
                "id");
        String capitulo =
                crear(token, "/presupuestos/" + v1 + "/capitulos", Map.of("descripcion", "Obra"), "capitulos[0].id");
        crear(
                token,
                "/presupuestos/" + v1 + "/capitulos/" + capitulo + "/rubros",
                Map.of("apuId", apu, "cantidad", 3),
                "presupuestoId");
        crear(token, "/presupuestos/" + v1 + "/cronograma", Map.of("unidadTiempo", "MES", "numeroPeriodos", 4), "id");
        crear(
                token,
                "/proyectos/" + proyectoId + "/firmantes",
                Map.of("nombre", "Ana", "cargo", "Directora", "rol", "APROBADO", "orden", 1),
                "id");
        crear(token, "/proyectos/" + proyectoId + "/presupuestos", Map.of("origenId", v1), "presupuestoId");
    }

    private String crear(String token, String ruta, Map<String, Object> cuerpo, String campo) {
        return given().contentType(JSON)
                .header("Authorization", "Bearer " + token)
                .body(cuerpo)
                .when()
                .post("/api/v1" + ruta)
                .then()
                .statusCode(201)
                .extract()
                .path(campo);
    }

    private void ejecutar(String sql) throws Exception {
        try (Connection con = ds.getConnection();
                Statement st = con.createStatement()) {
            st.executeUpdate(sql);
        }
    }

    private long contar(String sql) throws Exception {
        try (Connection con = ds.getConnection();
                Statement st = con.createStatement();
                ResultSet rs = st.executeQuery(sql)) {
            rs.next();
            return rs.getLong(1);
        }
    }

    @Test
    void plazo_con_unidad_desconocida_devuelve_400() {
        String token = AuthSupport.registrarConToken(mailbox, "plazo@ex.com");
        String id = crearProyecto(token, "Plazo");
        Map<String, Object> cuerpo = new java.util.HashMap<>(Map.of(
                "nombreProyecto", "X",
                "anio", 2026,
                "plazoEjecucion", 6,
                "plazoUnidad", "QUINCENA",
                "direccionInstitucional", "GAD"));
        for (String metodo : new String[] {"POST", "PUT"}) {
            given().contentType(JSON)
                    .header("Authorization", "Bearer " + token)
                    .body(cuerpo)
                    .request(metodo, "/api/v1/proyectos" + (metodo.equals("PUT") ? "/" + id : ""))
                    .then()
                    .statusCode(400)
                    .body("codigo", equalTo("validacion"))
                    .body("mensaje", equalTo("La unidad del plazo debe ser SEMANA o MES"));
        }
        // En la edición, la unidad en blanco sigue significando «no cambiar»; en ambas se admiten minúsculas.
        for (String unidad : new String[] {"", "semana"}) {
            cuerpo.put("plazoUnidad", unidad);
            given().contentType(JSON)
                    .header("Authorization", "Bearer " + token)
                    .body(cuerpo)
                    .put("/api/v1/proyectos/" + id)
                    .then()
                    .statusCode(200);
        }
    }

    /** Sin el campo no se toca; con {@code null} se borra. */
    @Test
    void la_fecha_de_inicio_se_puede_borrar() {
        String token = AuthSupport.registrarConToken(mailbox, "fecha@ex.com");
        String id = crearProyecto(token, "Con fecha");
        String sinFecha = "{\"nombreProyecto\": \"X\", \"direccionInstitucional\": \"GAD\"";
        for (String[] caso : new String[][] {
            {", \"fechaInicio\": \"2026-03-01\"}", "2026-03-01"},
            {"}", "2026-03-01"},
            {", \"fechaInicio\": null}", null},
            {"}", null}
        }) {
            for (String cuerpo : new String[] {sinFecha + caso[0], null}) {
                var peticion = given().contentType(JSON).header("Authorization", "Bearer " + token);
                (cuerpo == null
                                ? peticion.get("/api/v1/proyectos/" + id)
                                : peticion.body(cuerpo).put("/api/v1/proyectos/" + id))
                        .then()
                        .statusCode(200)
                        .body("fechaInicio", equalTo(caso[1]));
            }
        }
    }

    /** Plan 064: una etiqueta. Se pasa de cualquiera a cualquiera y sin el campo no se toca. */
    @Test
    void el_estado_se_cambia_a_mano_en_cualquier_sentido() {
        String token = AuthSupport.registrarConToken(mailbox, "estado@ex.com");
        String id = crearProyecto(token, "Con estado");
        String antes = "BORRADOR";
        for (String estado :
                new String[] {"FINALIZADO", "BORRADOR", "EN_PROCESO", "FINALIZADO", "EN_PROCESO", "BORRADOR", "BORRADOR"
                }) {
            editar(token, id, "").then().statusCode(200).body("estado", equalTo(antes));
            for (String malo : new String[] {"null", "\"\"", "\"OTRO\"", "\"finalizado\"", "1"}) {
                editar(token, id, ", \"estado\": " + malo)
                        .then()
                        .statusCode(400)
                        .body("codigo", equalTo("validacion"))
                        .body("mensaje", equalTo("El estado debe ser BORRADOR, EN_PROCESO o FINALIZADO"));
            }
            editar(token, id, ", \"estado\": \"" + estado + "\"")
                    .then()
                    .statusCode(200)
                    .body("estado", equalTo(estado))
                    .body("nombreProyecto", equalTo("Otro nombre"));
            antes = estado;
        }
        String ajeno = AuthSupport.registrarConToken(mailbox, "estado-ajeno@ex.com");
        for (String otro : new String[] {id, UUID_INEXISTENTE_V7}) {
            editar(ajeno, otro, ", \"estado\": \"FINALIZADO\"")
                    .then()
                    .statusCode(404)
                    .body("codigo", equalTo("no-encontrado"));
        }
    }

    @Test
    void un_finalizado_se_edita_y_se_copia_pero_no_se_elimina() {
        String token = AuthSupport.registrarConToken(mailbox, "finalizado@ex.com");
        String id = crearProyecto(token, "Terminado");
        editar(token, id, ", \"estado\": \"FINALIZADO\"").then().statusCode(200);

        editar(token, id, "").then().statusCode(200).body("estado", equalTo("FINALIZADO"));
        given().contentType(JSON)
                .header("Authorization", "Bearer " + token)
                .body("{}")
                .post("/api/v1/proyectos/" + id + "/copias")
                .then()
                .statusCode(201)
                .body("proyecto.estado", equalTo("BORRADOR"));
        eliminar(token, id)
                .then()
                .statusCode(400)
                .body("codigo", equalTo("validacion"))
                .body(
                        "mensaje",
                        equalTo("Un proyecto finalizado no se puede eliminar: cambia su estado para poder eliminarlo"));

        editar(token, id, ", \"estado\": \"EN_PROCESO\"").then().statusCode(200);
        eliminar(token, id).then().statusCode(204);
    }

    /** El total y las páginas son los de la búsqueda, no los de todos los proyectos del usuario. */
    @Test
    void la_lista_filtrada_cuenta_solo_lo_filtrado() {
        String token = AuthSupport.registrarConToken(mailbox, "filtro@ex.com");
        for (int i = 0; i < 3; i++) crearProyecto(token, "Puente " + i);
        String id = crearProyecto(token, "Vía");
        editar(token, id, ", \"estado\": \"EN_PROCESO\"").then().statusCode(200);
        for (var caso : Map.of(
                        "", 4, "&estado=EN_PROCESO", 1, "&estado=BORRADOR", 3, "&q=puente", 3, "&estado=FINALIZADO", 0)
                .entrySet()) {
            given().header("Authorization", "Bearer " + token)
                    .get("/api/v1/proyectos?size=2" + caso.getKey())
                    .then()
                    .statusCode(200)
                    .body("total", is(caso.getValue()))
                    .body("totalPaginas", is((caso.getValue() + 1) / 2))
                    .body("items.size()", is(Math.min(2, caso.getValue())));
        }
    }

    /** Cada una se aplica sobre lo que guardó la anterior, y la respuesta dice cómo quedó. */
    @Test
    void dos_ediciones_a_la_vez_no_se_pisan() throws Exception {
        String token = AuthSupport.registrarConToken(mailbox, "a-la-vez@ex.com");
        String id = crearProyecto(token, "Puente");
        try (ColaDeBloqueos cola = ColaDeBloqueos.retener(ds, "proyecto", id)) {
            cola.encolar(() -> editar(token, id, ", \"estado\": \"FINALIZADO\""));
            cola.encolar(() -> editar(token, id, ", \"plazoEjecucion\": 9"));
            cola.encolar(() -> editar(token, id, ""));
            var respuestas = cola.soltar();
            respuestas.forEach(r -> r.then().statusCode(200).body("estado", equalTo("FINALIZADO")));
            respuestas.getLast().then().body("plazoEjecucion", equalTo(9));
        }
    }

    /** Aunque la transacción ya lo hubiera leído, al bloquearlo se ve lo que otra guardó después. */
    @Test
    void bloquear_relee_el_proyecto_que_la_sesion_ya_tenia() {
        String token = AuthSupport.registrarConToken(mailbox, "releer@ex.com");
        UUID id = UUID.fromString(crearProyecto(token, "Puente"));
        QuarkusTransaction.requiringNew().run(() -> {
            Proyecto leido = proyectoRepository.find("publicId", id).firstResult();
            editar(token, id.toString(), ", \"plazoEjecucion\": 9").then().statusCode(200);
            Proyecto bloqueado = proyectoRepository
                    .bloquearDePropietario(id, leido.usuarioId)
                    .orElseThrow();
            assertEquals("9", String.valueOf(bloqueado.plazoEjecucion));
        });
    }

    @Test
    void eliminar_y_finalizar_a_la_vez_respetan_el_orden() throws Exception {
        String token = AuthSupport.registrarConToken(mailbox, "borrar-a-la-vez@ex.com");
        for (boolean primeroFinaliza : new boolean[] {true, false}) {
            String id = crearProyecto(token, "Puente");
            Callable<Response> finalizar = () -> editar(token, id, ", \"estado\": \"FINALIZADO\"");
            Callable<Response> eliminar = () -> eliminar(token, id);
            try (ColaDeBloqueos cola = ColaDeBloqueos.retener(ds, "proyecto", id)) {
                cola.encolar(primeroFinaliza ? finalizar : eliminar);
                cola.encolar(primeroFinaliza ? eliminar : finalizar);
                assertEquals(
                        primeroFinaliza ? List.of(200, 400) : List.of(204, 404),
                        cola.soltar().stream().map(Response::statusCode).toList());
            }
            assertEquals(
                    primeroFinaliza ? 1 : 0, contar("SELECT count(*) FROM proyecto WHERE public_id = '" + id + "'"));
        }
    }

    private static Response editar(String token, String id, String campos) {
        return given().contentType(JSON)
                .header("Authorization", "Bearer " + token)
                .body("{\"nombreProyecto\": \"Otro nombre\", \"direccionInstitucional\": \"GAD\"" + campos + "}")
                .put("/api/v1/proyectos/" + id);
    }

    private static Response eliminar(String token, String id) {
        return given().header("Authorization", "Bearer " + token).delete("/api/v1/proyectos/" + id);
    }
}
