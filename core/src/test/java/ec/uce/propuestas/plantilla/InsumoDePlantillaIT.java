package ec.uce.propuestas.plantilla;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import ec.uce.propuestas.support.ObraApi;
import ec.uce.propuestas.usuario.auth.RecordingEnviadorCorreo;
import io.quarkus.test.junit.QuarkusTest;
import io.restassured.path.json.JsonPath;
import io.restassured.response.ValidatableResponse;
import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.sql.DataSource;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInfo;

/**
 * Plan 053 — una plantilla reconoce el insumo por código, tipo, descripción y unidad, y nunca pone otro en su
 * lugar. Los códigos llevan el número de la prueba porque las bases centrales las ven todas.
 */
@QuarkusTest
class InsumoDePlantillaIT {

    private static final String OTRO_INSUMO = "codigo-de-otro-insumo";
    private static final String DERIVADO = "insumo-con-codigo-derivado";
    private static final String NO_EXISTE = "no-existe-en-base-proyecto";

    @Inject
    RecordingEnviadorCorreo mailbox;

    @Inject
    DataSource ds;

    @Inject
    EntityManager em;

    private String codigo;
    private ObraApi origen;

    @BeforeEach
    void abrirObra(TestInfo prueba) {
        String clave = Integer.toHexString(
                prueba.getTestMethod().orElseThrow().getName().hashCode());
        codigo = "EQ-" + clave;
        origen = ObraApi.nueva(mailbox, "p053b-" + clave + "@ex.com");
    }

    // ── El martillo que se volvía retroexcavadora ────────────────────────────

    @Test
    void plantilla_de_apu_no_toma_otro_insumo_con_el_mismo_codigo() throws Exception {
        String plantilla =
                plantillaDeApu(apuCon("EQUIPO", insumo(origen, "EQUIPO", "Martillo neumático", "h", "4.85")));
        ObraApi destino = ObraApi.conToken(origen.token);
        insumo(destino, "EQUIPO", "Retroexcavadora", "h", "32.40");

        ValidatableResponse creado = cargarApu(destino, plantilla)
                .statusCode(200)
                // El insumo está en dos filas y se avisa una vez.
                .body("advertencias", hasSize(1))
                .body("advertencias[0].insumoCodigo", equalTo(codigo))
                .body("advertencias[0].motivo", equalTo(OTRO_INSUMO))
                .body("advertencias[0].mensaje", containsString("«Martillo neumático» (h)"))
                .body("advertencias[0].mensaje", containsString("«Retroexcavadora» (h)"));

        List<Map<String, Object>> filas = filas(creado, "EQUIPO");
        assertEquals(2, filas.size());
        for (Map<String, Object> fila : filas) {
            assertEquals("Martillo neumático", fila.get("descripcion"));
            assertEquals(null, fila.get("insumoId"));
            assertCero(fila.get("costo"));
        }
        assertEquals(List.of(codigo + "|Retroexcavadora|32.400000"), insumosDe(destino.proyectoId));
    }

    @Test
    void plantilla_de_proyecto_no_toma_otro_insumo_con_el_mismo_codigo() throws Exception {
        String martillo = insumo(origen, "EQUIPO", "Martillo neumático", "h", "4.85");
        String capitulo = origen.capitulo("Obra");
        origen.rubro(capitulo, apuCon("EQUIPO", martillo), "1");
        String otroApu = origen.apu("A2");
        origen.fila(otroApu, "EQUIPO", martillo, "1", "1");
        origen.rubro(capitulo, otroApu, "1");
        String plantilla = plantillaDeProyecto();
        central("EQUIPO", "Retroexcavadora", "h", "32.40");

        JsonPath creado = aplicarProyecto(plantilla)
                .statusCode(200)
                .body("advertencias", hasSize(1))
                // El código es de una retroexcavadora que está en la base, no en el proyecto.
                .body("advertencias[0].motivo", equalTo(NO_EXISTE))
                .extract()
                .jsonPath();

        assertEquals(List.of(), insumosDe(creado.getString("proyecto.id")));
        assertEquals(
                List.of(
                        "Martillo neumático|h|0.000000",
                        "Martillo neumático|h|0.000000",
                        "Martillo neumático|h|0.000000"),
                filasDeProyecto(creado.getString("proyecto.id"), "EQUIPO"));
    }

    // ── Se sigue buscando en las demás bases, en el mismo orden ──────────────

    @Test
    void si_el_primero_no_coincide_sigue_con_los_demas_y_copia_con_un_codigo_derivado() throws Exception {
        String plantilla =
                plantillaDeApu(apuCon("EQUIPO", insumo(origen, "EQUIPO", "Martillo neumático", "h", "4.85")));
        ObraApi destino = ObraApi.conToken(origen.token);
        insumo(destino, "EQUIPO", "Retroexcavadora", "h", "32.40");
        central("EQUIPO", "Volqueta", "h", "25.00");
        // Con otra escritura sí es el mismo. El primero de los que coinciden es el más antiguo.
        central("EQUIPO", "MARTILLO  NEUMATICO", "h", "5.10");
        central("EQUIPO", "Martillo neumático", "h", "9.99");

        // 1 h × 5.10 en cada una de las dos filas.
        for (int vez = 0; vez < 2; vez++) {
            // Se avisa también la segunda vez: el proyecto sigue teniendo ese código en otro insumo.
            ValidatableResponse creado = cargarApu(destino, plantilla)
                    .statusCode(200)
                    .body("advertencias", hasSize(1))
                    .body("advertencias[0].motivo", equalTo(DERIVADO));
            for (Map<String, Object> fila : filas(creado, "EQUIPO")) {
                assertEquals(0, new BigDecimal(fila.get("costo").toString()).compareTo(new BigDecimal("5.10")));
            }
        }
        // La segunda carga reutiliza la copia.
        assertEquals(
                List.of(codigo + "|Retroexcavadora|32.400000", codigo + " (2)|MARTILLO  NEUMATICO|5.100000"),
                insumosDe(destino.proyectoId));
    }

    @Test
    void no_se_usa_la_base_personal_de_otro_usuario() throws Exception {
        String plantilla =
                plantillaDeApu(apuCon("EQUIPO", insumo(origen, "EQUIPO", "Martillo neumático", "h", "4.85")));
        ObraApi vecino = ObraApi.nueva(mailbox, "p055-vecino@ex.com");
        personal(vecino, false, "EQUIPO", "Martillo neumático", "h", "5.10");

        quedaPendiente(plantilla);

        // La propia sí vale: lo que cambia es el dueño.
        personal(origen, false, "EQUIPO", "Martillo neumático", "h", "6.20");
        ObraApi destino = ObraApi.conToken(origen.token);
        for (Map<String, Object> fila : filas(cargarApu(destino, plantilla).statusCode(201), "EQUIPO")) {
            assertCosto("6.20", fila);
        }
    }

    @Test
    void no_se_usan_las_bases_archivadas() throws Exception {
        String plantilla =
                plantillaDeApu(apuCon("EQUIPO", insumo(origen, "EQUIPO", "Martillo neumático", "h", "4.85")));
        base("CENTRAL", null, true, "EQUIPO", "Martillo neumático", "h", "5.10");
        personal(origen, true, "EQUIPO", "Martillo neumático", "h", "6.20");

        quedaPendiente(plantilla);
    }

    @Test
    void las_bases_centrales_van_antes_que_las_personales() throws Exception {
        String plantilla =
                plantillaDeApu(apuCon("EQUIPO", insumo(origen, "EQUIPO", "Martillo neumático", "h", "4.85")));
        // La personal es la más antigua: solo el tipo de base la pone detrás.
        personal(origen, false, "EQUIPO", "Martillo neumático", "h", "6.20");
        central("EQUIPO", "Martillo neumático", "h", "5.10");
        ObraApi destino = ObraApi.conToken(origen.token);

        for (Map<String, Object> fila : filas(cargarApu(destino, plantilla).statusCode(201), "EQUIPO")) {
            assertCosto("5.10", fila);
        }
    }

    /** El usuario renombró su insumo: la plantilla trae el de antes, que sale del catálogo a otro precio. */
    @Test
    void si_el_proyecto_renombro_el_insumo_se_avisa_cual_se_uso() throws Exception {
        String martillo = insumo(origen, "EQUIPO", "Martillo", "h", "4.85");
        String plantilla = plantillaDeApu(apuCon("EQUIPO", martillo));
        origen.req()
                .body(Map.of("descripcion", "Martillo de 20 kg", "unidad", "h", "precioUnitario", "6.00"))
                .put("/api/v1/proyectos/" + origen.proyectoId + "/insumos/" + martillo)
                .then()
                .statusCode(200);

        // Sin otro donde buscar, queda pendiente y se dice qué hacer.
        cargarApu(origen, plantilla)
                .statusCode(200)
                .body("advertencias.motivo", contains(OTRO_INSUMO))
                .body(
                        "advertencias[0].mensaje",
                        equalTo("La plantilla usa «Martillo» (h), pero en tu proyecto ese código es de "
                                + "«Martillo de 20 kg» (h). Elige el insumo en la fila o completa su precio"));

        central("EQUIPO", "Martillo", "h", "5.10");
        ValidatableResponse creado = cargarApu(origen, plantilla)
                .statusCode(200)
                .body("advertencias", hasSize(1))
                .body("advertencias[0].insumoCodigo", equalTo(codigo))
                .body("advertencias[0].motivo", equalTo(DERIVADO))
                .body(
                        "advertencias[0].mensaje",
                        equalTo("«Martillo» (h), a 5.10, está en tu proyecto con el código " + codigo + " (2), porque "
                                + codigo + " es de «Martillo de 20 kg» (h)"));
        for (Map<String, Object> fila : filas(creado, "EQUIPO")) {
            assertEquals("Martillo", fila.get("descripcion"));
        }
    }

    // ── El mismo insumo con otro código ──────────────────────────────────────

    @Test
    void en_el_proyecto_se_reconoce_el_mismo_insumo_aunque_tenga_otro_codigo() throws Exception {
        String original = codigo;
        String plantilla =
                plantillaDeApu(apuCon("EQUIPO", insumo(origen, "EQUIPO", "Martillo neumático", "h", "4.85")));
        ObraApi destino = ObraApi.conToken(origen.token);
        insumo(destino, "EQUIPO", "Retroexcavadora", "h", "32.40");
        codigo = original + "-B";
        insumo(destino, "EQUIPO", "MARTILLO NEUMATICO", "h", "7.00");

        ValidatableResponse creado =
                cargarApu(destino, plantilla).statusCode(201).body("advertencias", nullValue());
        for (Map<String, Object> fila : filas(creado, "EQUIPO")) assertCosto("7.00", fila);

        // Con dos iguales no se elige ninguno: se sigue buscando y, si no hay más, queda pendiente.
        codigo = original + "-C";
        insumo(destino, "EQUIPO", "Martillo neumático", "h", "9.00");
        creado = cargarApu(destino, plantilla).statusCode(200).body("advertencias.motivo", contains(OTRO_INSUMO));
        for (Map<String, Object> fila : filas(creado, "EQUIPO")) assertCosto("0", fila);

        codigo = original;
        central("EQUIPO", "Martillo neumático", "h", "5.10");
        creado = cargarApu(destino, plantilla).statusCode(200).body("advertencias.motivo", contains(DERIVADO));
        for (Map<String, Object> fila : filas(creado, "EQUIPO")) assertCosto("5.10", fila);
    }

    /** Dos códigos del catálogo con la misma descripción y otro precio siguen siendo dos al aplicar. */
    @Test
    void lo_que_se_copia_durante_la_aplicacion_no_cuenta_como_ya_presente() throws Exception {
        String primero = codigo;
        String apu = apuCon("EQUIPO", insumo(origen, "EQUIPO", "Martillo neumático", "h", "4.85"));
        central("EQUIPO", "Martillo neumático", "h", "5.10");
        codigo = primero + "-B";
        origen.fila(apu, "EQUIPO", insumo(origen, "EQUIPO", "Martillo neumático", "h", "8.00"), "1", "1");
        central("EQUIPO", "Martillo neumático", "h", "9.00");
        ObraApi destino = ObraApi.conToken(origen.token);

        List<Map<String, Object>> filas =
                filas(cargarApu(destino, plantillaDeApu(apu)).statusCode(201), "EQUIPO");

        assertCosto("5.10", filas.get(0));
        assertCosto("5.10", filas.get(1));
        assertCosto("9.00", filas.get(2));
    }

    /** La base del proyecto se lee una vez, no una por fila. */
    @Test
    void aplicar_muchas_filas_no_consulta_la_base_del_proyecto_por_cada_una() throws Exception {
        String original = codigo;
        String apu = origen.apu("A1");
        ObraApi destino = ObraApi.conToken(origen.token);
        for (int i = 0; i < 12; i++) {
            codigo = original + "-" + i;
            origen.fila(apu, "EQUIPO", insumo(origen, "EQUIPO", "Equipo " + i, "h", "1"), "1", "1");
            codigo = original + "-Z" + i;
            insumo(destino, "EQUIPO", "Equipo " + i, "h", "2");
        }
        String plantilla = plantillaDeApu(apu);
        Statistics estadisticas =
                em.getEntityManagerFactory().unwrap(SessionFactory.class).getStatistics();
        boolean activas = estadisticas.isStatisticsEnabled();
        estadisticas.setStatisticsEnabled(true);
        estadisticas.clear();

        cargarApu(destino, plantilla).statusCode(201);

        long consultas = List.of(estadisticas.getQueries()).stream()
                .filter(q -> q.matches("(?is).*from \\S*\\bInsumo\\b.*"))
                .mapToLong(q -> estadisticas.getQueryStatistics(q).getExecutionCount())
                .sum();
        estadisticas.setStatisticsEnabled(activas);
        assertTrue(consultas >= 1 && consultas <= 3, "consultas de insumos: " + consultas);
    }

    @Test
    void la_plantilla_guardada_con_un_codigo_derivado_encuentra_el_original() throws Exception {
        String original = codigo;
        codigo = original + " (2)";
        String plantilla =
                plantillaDeApu(apuCon("EQUIPO", insumo(origen, "EQUIPO", "Martillo neumático", "h", "4.85")));
        codigo = original;
        central("EQUIPO", "Martillo neumático", "h", "5.10");
        ObraApi destino = ObraApi.conToken(origen.token);

        cargarApu(destino, plantilla).statusCode(201);

        assertEquals(List.of(original + "|Martillo neumático|5.100000"), insumosDe(destino.proyectoId));
    }

    // ── Tipo distinto: 350 kg de cemento eran 350 volquetas ──────────────────

    @Test
    void un_codigo_del_proyecto_con_otro_tipo_no_se_reutiliza() throws Exception {
        ObraApi destino = ObraApi.conToken(origen.token);
        insumo(destino, "TRANSPORTE", "Volqueta", "h", "31.80");
        central("MATERIAL", "Cemento", "kg", "0.18");
        // También con una plantilla antigua, que solo trae el código.
        String antigua = plantillaAntigua("MATERIAL");
        String nueva = plantillaDeApu(apuCon("MATERIAL", insumo(origen, "MATERIAL", "Cemento", "kg", "0.18")));

        for (String plantilla : List.of(antigua, nueva)) {
            Map<String, Object> fila = filas(cargarApu(destino, plantilla).statusCode(201), "MATERIAL")
                    .getFirst();
            assertEquals("Cemento", fila.get("descripcion"));
            assertEquals("kg", fila.get("unidad"));
        }
        assertEquals(
                List.of(codigo + "|Volqueta|31.800000", codigo + " (2)|Cemento|0.180000"),
                insumosDe(destino.proyectoId));
    }

    // ── Filas pendientes ─────────────────────────────────────────────────────

    @Test
    void la_fila_pendiente_conserva_descripcion_y_unidad_tambien_al_guardarla_otra_vez() throws Exception {
        String plantilla = plantillaDeApu(apuCon("MATERIAL", insumo(origen, "MATERIAL", "Cemento", "kg", "0.18")));
        ObraApi destino = ObraApi.conToken(origen.token);

        for (int vez = 0; vez < 2; vez++) {
            ValidatableResponse creado = cargarApu(destino, plantilla)
                    .statusCode(200)
                    .body("advertencias", hasSize(1))
                    .body("advertencias[0].motivo", equalTo(NO_EXISTE));
            Map<String, Object> fila = filas(creado, "MATERIAL").getFirst();
            assertEquals("Cemento", fila.get("descripcion"));
            assertEquals("kg", fila.get("unidad"));
            assertCero(fila.get("costo"));
            plantilla = plantillaDeApu(creado.extract().path("id"));
        }
    }

    // ── Plantillas antiguas ──────────────────────────────────────────────────

    @Test
    void una_plantilla_antigua_se_resuelve_por_codigo_y_tipo_y_recibe_herramienta_menor() throws Exception {
        ObraApi destino = ObraApi.conToken(origen.token);
        insumo(destino, "EQUIPO", "Retroexcavadora", "h", "32.40");

        ValidatableResponse creado =
                cargarApu(destino, plantillaAntigua("EQUIPO")).statusCode(201).body("advertencias", nullValue());

        List<Map<String, Object>> filas = filas(creado, "EQUIPO");
        assertEquals(
                List.of("Retroexcavadora"),
                filas.stream().map(f -> f.get("descripcion")).toList());
        assertTrue(tieneHerramientaMenor(creado));
    }

    // ── Herramienta menor ────────────────────────────────────────────────────

    @Test
    void no_se_anade_herramienta_menor_si_el_apu_original_no_la_tenia() throws Exception {
        String apu = apuCon("EQUIPO", insumo(origen, "EQUIPO", "Martillo neumático", "h", "4.85"));
        String manoObra = origen.insumo("MO-1", "MANO_OBRA", "10");
        origen.fila(apu, "MANO_OBRA", manoObra, "1", "1");
        origen.rubro(origen.capitulo("Obra"), apu, "1");
        quitarHerramientaMenor(apu);
        // La edición recalcula ya sin esa fila: 2 × 4.85 + 10.
        origen.cambiarHerramientaMenor("0.1000").then().statusCode(200);
        assertCostoDirecto("19.70", origen.leer("/api/v1/apus/" + apu).getString("costoDirecto"));

        ValidatableResponse copia = cargarApu(origen, plantillaDeApu(apu)).statusCode(201);
        assertFalse(tieneHerramientaMenor(copia));
        assertCostoDirecto("19.70", copia.extract().jsonPath().getString("costoDirecto"));

        String deProyecto =
                aplicarProyecto(plantillaDeProyecto()).extract().jsonPath().getString("proyecto.id");
        assertEquals(0, filasHerramientaMenor(deProyecto));

        // Con la fila en el original, la copia también la tiene.
        String conHm = origen.apu("A9");
        origen.fila(conHm, "MANO_OBRA", manoObra, "1", "1");
        assertTrue(
                tieneHerramientaMenor(cargarApu(origen, plantillaDeApu(conHm)).statusCode(201)));
    }

    @Test
    void la_plantilla_guarda_que_insumo_es_pero_no_su_precio() throws Exception {
        String plantilla =
                plantillaDeApu(apuCon("EQUIPO", insumo(origen, "EQUIPO", "Martillo neumático", "h", "4.85")));

        origen.req()
                .get("/api/v1/plantillas-apu/" + plantilla)
                .then()
                .statusCode(200)
                .body("snapshotSecciones.sinHerramientaMenor", nullValue())
                .body("snapshotSecciones.secciones[0].lineas[1].insumoCodigo", equalTo(codigo))
                .body("snapshotSecciones.secciones[0].lineas[1].insumoDescripcion", equalTo("Martillo neumático"))
                .body("snapshotSecciones.secciones[0].lineas[1].insumoUnidad", equalTo("h"))
                .body("snapshotSecciones.secciones.tipo", contains("EQUIPO", "MANO_OBRA", "MATERIAL", "TRANSPORTE"))
                .body(not(containsString("4.85")));
    }

    // ── Ayudas ───────────────────────────────────────────────────────────────

    /** APU con dos filas iguales del insumo: 1 × 1. */
    private String apuCon(String seccion, String insumoId) {
        String apu = origen.apu("A1");
        for (int i = 0; i < 2; i++) {
            origen.fila(apu, seccion, insumoId, "1", seccion.equals("MATERIAL") ? null : "1");
        }
        return apu;
    }

    private String insumo(ObraApi obra, String tipo, String descripcion, String unidad, String precio) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("codigo", codigo);
        body.put("tipo", tipo);
        body.put("descripcion", descripcion);
        body.put("unidad", unidad);
        body.put("precioUnitario", precio);
        return obra.req()
                .body(body)
                .post("/api/v1/proyectos/" + obra.proyectoId + "/insumos")
                .then()
                .statusCode(201)
                .extract()
                .path("id");
    }

    private String plantillaDeApu(String apuId) {
        return origen.req()
                .body(Map.of("nombre", "Plantilla de prueba"))
                .post("/api/v1/apus/" + apuId + "/guardar-plantilla")
                .then()
                .statusCode(201)
                .extract()
                .path("id");
    }

    private String plantillaDeProyecto() {
        return origen.req()
                .body(Map.of("nombre", "Plantilla de prueba"))
                .post("/api/v1/proyectos/" + origen.proyectoId + "/guardar-plantilla")
                .then()
                .statusCode(201)
                .extract()
                .path("id");
    }

    private ValidatableResponse cargarApu(ObraApi destino, String plantilla) {
        return destino.req()
                .body(Map.of("descripcion", "Desde plantilla", "unidad", "u", "plantillaId", plantilla))
                .post("/api/v1/presupuestos/" + destino.presupuestoId + "/apus")
                .then();
    }

    private ValidatableResponse aplicarProyecto(String plantilla) {
        return origen.req()
                .body(Map.of("nombre", "Obra nueva"))
                .post("/api/v1/proyectos/desde-plantilla/" + plantilla)
                .then();
    }

    private static List<Map<String, Object>> filas(ValidatableResponse creado, String seccion) {
        return creado.extract()
                .jsonPath()
                .getList("secciones.find { it.tipo == '" + seccion + "' }.detalles.findAll { !it.esHerramientaMenor }");
    }

    private static boolean tieneHerramientaMenor(ValidatableResponse creado) {
        return !creado.extract()
                .jsonPath()
                .getList("secciones.find { it.tipo == 'EQUIPO' }.detalles.findAll { it.esHerramientaMenor }")
                .isEmpty();
    }

    private static void assertCero(Object valor) {
        assertEquals(0, new BigDecimal(valor.toString()).signum());
    }

    private static void assertCosto(String esperado, Map<String, Object> fila) {
        assertEquals(
                0,
                new BigDecimal(esperado)
                        .compareTo(new BigDecimal(fila.get("costo").toString())),
                "" + fila);
    }

    private static void assertCostoDirecto(String esperado, String real) {
        assertEquals(0, new BigDecimal(esperado).compareTo(new BigDecimal(real)), real);
    }

    /** Sus dos filas quedan sin insumo y a 0, y al proyecto no entra nada. */
    private void quedaPendiente(String plantilla) throws Exception {
        ObraApi destino = ObraApi.conToken(origen.token);
        ValidatableResponse creado =
                cargarApu(destino, plantilla).statusCode(200).body("advertencias.motivo", contains(NO_EXISTE));
        List<Map<String, Object>> filas = filas(creado, "EQUIPO");
        assertEquals(2, filas.size());
        for (Map<String, Object> fila : filas) {
            assertEquals(null, fila.get("insumoId"));
            assertCero(fila.get("costo"));
        }
        assertEquals(List.of(), insumosDe(destino.proyectoId));
    }

    private void central(String tipo, String descripcion, String unidad, String precio) throws Exception {
        base("CENTRAL", null, false, tipo, descripcion, unidad, precio);
    }

    private void personal(
            ObraApi dueno, boolean archivada, String tipo, String descripcion, String unidad, String precio)
            throws Exception {
        base("PERSONAL", dueno.proyectoId, archivada, tipo, descripcion, unidad, precio);
    }

    /** Una base con un solo insumo. Si es PERSONAL, del dueño de ese proyecto. */
    private void base(
            String tipoBase,
            String proyecto,
            boolean archivada,
            String tipo,
            String descripcion,
            String unidad,
            String precio)
            throws Exception {
        leer("""
                WITH b AS (INSERT INTO base_insumos (nombre, tipo, usuario_id, archivada)
                           VALUES ('Base de prueba', ?, (SELECT usuario_id FROM proyecto WHERE public_id = ?::uuid),
                                   ?::boolean) RETURNING id)
                INSERT INTO insumo (base_id, codigo, tipo, descripcion, unidad, precio_unitario)
                SELECT id, ?, ?, ?, ?, ?::numeric FROM b RETURNING codigo
                """, tipoBase, proyecto, "" + archivada, codigo, tipo, descripcion, unidad, precio);
    }

    /** Como las guardaba el sistema antes del plan 053: solo el código, y sin declarar herramienta menor. */
    private String plantillaAntigua(String seccion) throws Exception {
        return leer("""
                        INSERT INTO plantilla_apu (nombre, tipo, usuario_id, unidad, snapshot_secciones)
                        SELECT 'Antigua', 'PERSONAL', usuario_id, 'u', jsonb_build_object('secciones',
                          jsonb_build_array(jsonb_build_object('tipo', ?::text, 'lineas', jsonb_build_array(
                            jsonb_build_object('insumoCodigo', ?::text, 'cantidad', '1', 'rendimiento', '1')))))
                        FROM proyecto WHERE public_id = ?::uuid RETURNING public_id::text
                        """, seccion, codigo, origen.proyectoId).getFirst();
    }

    private void quitarHerramientaMenor(String apu) throws Exception {
        leer("""
                DELETE FROM apu_detalle d USING apu_seccion s, apu a WHERE s.id = d.seccion_id AND a.id = s.apu_id
                AND d.es_herramienta_menor AND a.public_id = ?::uuid RETURNING d.descripcion
                """, apu);
    }

    private long filasHerramientaMenor(String proyecto) throws Exception {
        return Long.parseLong(leer("""
                        SELECT count(*) FROM apu_detalle d JOIN apu_seccion s ON s.id = d.seccion_id
                        JOIN apu a ON a.id = s.apu_id JOIN presupuesto p ON p.id = a.presupuesto_id
                        JOIN proyecto y ON y.id = p.proyecto_id WHERE d.es_herramienta_menor AND y.public_id = ?::uuid
                        """, proyecto).getFirst());
    }

    private List<String> filasDeProyecto(String proyecto, String seccion) throws Exception {
        return leer("""
                SELECT concat_ws('|', d.descripcion, d.unidad, d.costo) FROM apu_detalle d
                JOIN apu_seccion s ON s.id = d.seccion_id JOIN apu a ON a.id = s.apu_id
                JOIN presupuesto p ON p.id = a.presupuesto_id JOIN proyecto y ON y.id = p.proyecto_id
                WHERE NOT d.es_herramienta_menor AND y.public_id = ?::uuid AND s.tipo = ? ORDER BY d.id
                """, proyecto, seccion);
    }

    private List<String> insumosDe(String proyecto) throws Exception {
        return leer("""
                SELECT concat_ws('|', i.codigo, i.descripcion, i.precio_unitario) FROM insumo i
                JOIN base_insumos b ON b.id = i.base_id JOIN proyecto y ON y.id = b.proyecto_id
                WHERE y.public_id = ?::uuid ORDER BY i.id
                """, proyecto);
    }

    private List<String> leer(String sql, String... valores) throws Exception {
        try (Connection con = ds.getConnection();
                PreparedStatement ps = con.prepareStatement(sql)) {
            for (int i = 0; i < valores.length; i++) ps.setString(i + 1, valores[i]);
            try (ResultSet rs = ps.executeQuery()) {
                List<String> filas = new ArrayList<>();
                while (rs.next()) filas.add(rs.getString(1));
                return filas;
            }
        }
    }
}
