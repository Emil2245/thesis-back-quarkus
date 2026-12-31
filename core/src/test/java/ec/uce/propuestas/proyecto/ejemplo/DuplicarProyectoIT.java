package ec.uce.propuestas.proyecto.ejemplo;

import static io.restassured.RestAssured.given;
import static io.restassured.http.ContentType.JSON;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.hasSize;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

import ec.uce.propuestas.support.ColaDeBloqueos;
import ec.uce.propuestas.support.ObraApi;
import ec.uce.propuestas.support.ProyectosSembrados;
import ec.uce.propuestas.support.ProyectosSembrados.Version;
import io.quarkus.test.junit.QuarkusTest;
import io.restassured.path.json.JsonPath;
import io.restassured.response.Response;
import jakarta.inject.Inject;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Plan 061: duplicar un proyecto propio y copiar solo la estructura, por la API. Tulcán es de john. */
@QuarkusTest
class DuplicarProyectoIT {

    private static final String PROYECTOS = "/api/v1/proyectos/";
    private static final String EJEMPLOS = "/api/v1/proyectos-ejemplo/";
    private static final String NO_EXISTE = "0192f6c4-7c8a-7000-8000-000000000999";
    private static final String CLAVE = "User123123";

    @Inject
    DataSource ds;

    ProyectosSembrados base;
    Version tulcan;
    Version lico;
    String admin;
    String john;
    String ana;

    @BeforeEach
    void migrar() {
        base = ProyectosSembrados.migrar(ds);
        tulcan = base.version(ProyectosSembrados.TULCAN, 1);
        lico = base.version(ProyectosSembrados.LICO, 1);
        base.ejecutar("UPDATE usuario SET password_hash = "
                + "(SELECT password_hash FROM usuario WHERE email = 'john@uce.edu.ec')");
        admin = entrar(ProyectosSembrados.ADMIN);
        john = entrar("john@uce.edu.ec");
        ana = entrar("ana@gmail.com");
    }

    /** Los precios son los del proyecto aunque la base central tenga otros, y los firmantes, del mismo usuario. */
    @Test
    void la_copia_de_uno_propio_lleva_todo_menos_la_marca() {
        cambiarUnPrecio(john, tulcan.proyecto());
        base.ejecutar("UPDATE insumo SET precio_unitario = precio_unitario * 3, updated_at = now() WHERE base_id IN "
                + "(SELECT id FROM base_insumos WHERE tipo = 'CENTRAL')");
        base.ejecutar("INSERT INTO firmante (proyecto_id, nombre, cargo, rol, orden) VALUES (" + tulcan.proyectoId()
                + ", 'Ada', 'Ingeniera', 'CONSOLIDADO', 1), (" + tulcan.proyectoId()
                + ", 'Luz', 'Directora', 'APROBADO', 2)");
        base.ejecutar("UPDATE proyecto SET disponible_para_copiar = true, estado = 'FINALIZADO' WHERE id = "
                + tulcan.proyectoId());
        List<String> original = base.contenidoDeProyecto(tulcan.proyectoId());

        Response r = duplicar(john, tulcan.proyecto(), "Mi segunda obra", null);

        r.then()
                .statusCode(201)
                .body("proyecto.nombreProyecto", equalTo("Mi segunda obra"))
                .body("proyecto.estado", equalTo("BORRADOR"))
                .body("proyecto.disponibleParaCopiar", equalTo(false))
                .body("preciosActualizados", equalTo(0))
                .body("insumosSinBaseCentral", equalTo(0));
        long copia = id(r);
        assertEquals(original, base.contenidoDeProyecto(copia));
        assertEquals(original, base.contenidoDeProyecto(tulcan.proyectoId()));
        assertEquals(firmantes(tulcan.proyectoId()), firmantes(copia));
        assertEquals(2, firmantes(copia).size());
        assertEquals(
                List.of(tulcan.proyecto() + "|" + r.path("proyecto.id") + "|propio|TODO|0|" + tulcan.usuarioId()),
                base.leer("SELECT concat_ws('|', detalle->>'proyectoOrigenId', entidad_public_id, detalle->>'origen', "
                        + "detalle->>'contenido', detalle->>'preciosActualizados', usuario_id) FROM log_actividad "
                        + "WHERE evento = 'proyecto.duplicado'"));

        // Son dos proyectos distintos: cambiar o borrar uno no toca el otro.
        ponerPrecio(john, r.path("proyecto.id"), "55.55");
        assertEquals(original, base.contenidoDeProyecto(tulcan.proyectoId()));
        assertNotEquals(original, base.contenidoDeProyecto(copia));
        ObraApi.req(john).delete(PROYECTOS + r.path("proyecto.id")).then().statusCode(204);
        assertEquals(original, base.contenidoDeProyecto(tulcan.proyectoId()));
    }

    /** El mismo 404 si no existe o es de otro, también para un administrador y también si está ofrecido. */
    @Test
    void solo_el_dueno_duplica() {
        String noExiste = duplicar(john, NO_EXISTE, null, null)
                .then()
                .statusCode(404)
                .extract()
                .asString();
        long antes = proyectos();
        for (Response r : List.of(
                duplicar(ana, tulcan.proyecto(), null, null),
                duplicar(admin, tulcan.proyecto(), null, null),
                duplicar(john, lico.proyecto(), null, null),
                duplicar(ana, tulcan.proyecto(), null, "ESTRUCTURA"))) {
            assertEquals(404 + noExiste, r.statusCode() + r.asString());
        }
        given().contentType(JSON)
                .body("{}")
                .post(copias(tulcan.proyecto()))
                .then()
                .statusCode(401);
        for (Response r : List.of(
                duplicar(john, "no-es-uuid", null, null),
                duplicar(john, tulcan.proyecto(), "x".repeat(201), null),
                duplicar(john, tulcan.proyecto(), null, "CASI_TODO"),
                duplicar(john, tulcan.proyecto(), null, ""),
                ObraApi.req(john).body("{\"contenido\": 1}").post(copias(tulcan.proyecto())),
                copiarEjemplo("CASI_TODO"),
                ObraApi.req(john).post(copias(tulcan.proyecto())))) {
            r.then().statusCode(400).body("codigo", equalTo("validacion"));
        }
        assertEquals(antes, proyectos());

        // Un administrador sí duplica lo suyo, y por aquí con sus propios precios y firmantes.
        duplicar(admin, lico.proyecto(), null, "TODO").then().statusCode(201).body("preciosActualizados", equalTo(0));
    }

    /** Copiar un ejemplo, duplicar la copia y duplicar otra vez: ya no dependen del ejemplo ni de su base. */
    @Test
    void la_copia_de_una_copia_es_igual() {
        String primera = copiarEjemplo(null).then().statusCode(201).extract().path("proyecto.id");
        base.ejecutar("UPDATE proyecto SET disponible_para_copiar = false WHERE id = " + lico.proyectoId());
        base.ejecutar("UPDATE usuario SET activo = false WHERE email = '" + ProyectosSembrados.ADMIN + "'");
        copiarEjemplo(null).then().statusCode(404);
        base.ejecutar("DELETE FROM base_insumos WHERE tipo = 'CENTRAL'");

        Response segunda = duplicar(john, primera, null, null);
        Response tercera = duplicar(john, segunda.path("proyecto.id"), null, "TODO");

        List<String> original = base.contenidoDeProyecto(lico.proyectoId());
        assertEquals(original, base.contenidoDeProyecto(id(segunda)));
        assertEquals(original, base.contenidoDeProyecto(id(tercera)));
        assertEquals(List.of("567376.320000", "603591.860000"), totales(tercera.path("proyecto.id")));
        duplicar(ana, primera, null, null).then().statusCode(404);
    }

    /** Un insumo de la base personal usado directamente se vuelve del proyecto, con su precio: los totales no cambian. */
    @Test
    void un_insumo_de_la_base_personal_pasa_a_ser_del_proyecto_nuevo() {
        base.ejecutar("INSERT INTO base_insumos (nombre, tipo, usuario_id) VALUES ('Mis precios', 'PERSONAL', "
                + tulcan.usuarioId() + ")");
        base.ejecutar(
                "INSERT INTO insumo (base_id, codigo, tipo, descripcion, unidad, precio_unitario) SELECT max(id), "
                        + "'MIO-1', 'MATERIAL', 'Material propio', 'kg', 3.21 FROM base_insumos");
        base.ejecutar("UPDATE apu_detalle SET insumo_id = (SELECT max(id) FROM insumo) WHERE id = "
                + "(SELECT min(d.id) FROM apu_detalle d JOIN apu_seccion s ON s.id = d.seccion_id JOIN apu a "
                + "ON a.id = s.apu_id WHERE s.tipo = 'MATERIAL' AND a.presupuesto_id = " + tulcan.id() + ")");

        long copia = id(duplicar(john, tulcan.proyecto(), null, null));

        assertEquals(
                List.of("3.210000|1"),
                base.leer("SELECT concat_ws('|', i.precio_unitario, count(d.id)) FROM insumo i JOIN base_insumos b "
                        + "ON b.id = i.base_id JOIN apu_detalle d ON d.insumo_id = i.id WHERE b.proyecto_id = " + copia
                        + " AND i.codigo = 'MIO-1' GROUP BY i.precio_unitario"));
        base.ejecutar("UPDATE insumo SET precio_unitario = 50 WHERE base_id IN "
                + "(SELECT id FROM base_insumos WHERE tipo = 'PERSONAL')");
        assertEquals(
                List.of("0"),
                base.leer("SELECT count(*) FROM insumo i JOIN base_insumos b ON b.id = i.base_id "
                        + "WHERE b.proyecto_id = " + copia + " AND i.precio_unitario = 50 AND i.codigo = 'MIO-1'"));
    }

    @Test
    void dos_duplicados_a_la_vez_y_el_borrado_espera() throws Exception {
        base.ejecutar("UPDATE proyecto SET estado = 'BORRADOR' WHERE id = " + tulcan.proyectoId());
        List<String> original = base.contenidoDeProyecto(tulcan.proyectoId());
        try (ColaDeBloqueos cola =
                ColaDeBloqueos.retener(ds, "presupuesto", tulcan.publicId().toString())) {
            cola.encolar(() -> duplicar(john, tulcan.proyecto(), null, null));
            cola.encolar(() -> duplicar(john, tulcan.proyecto(), null, "ESTRUCTURA"));
            cola.encolar(() -> ObraApi.req(john).delete(PROYECTOS + tulcan.proyecto()));
            List<Response> r = cola.soltar();
            assertEquals(
                    List.of(201, 201, 204), r.stream().map(Response::statusCode).toList());
            assertEquals(original, base.contenidoDeProyecto(id(r.getFirst())));
            duplicar(john, tulcan.proyecto(), null, null).then().statusCode(404);
        }
    }

    /** La copia pedida mientras se guardan los parámetros lleva los nuevos, con los importes que les tocan. */
    @Test
    void duplicar_espera_a_quien_edita_los_parametros() throws Exception {
        List<String> antes = base.contenidoDeProyecto(tulcan.proyectoId());
        String indirecto = base.leer("SELECT porcentaje_indirecto FROM parametros_proyecto WHERE proyecto_id = "
                        + tulcan.proyectoId())
                .getFirst();
        try (ColaDeBloqueos cola =
                ColaDeBloqueos.retener(ds, "proyecto", tulcan.proyecto().toString())) {
            cola.encolar(() -> ObraApi.req(john)
                    .body(Map.of(
                            "porcentajeHerramientaMenor", "0.0700",
                            "porcentajeIndirecto", indirecto,
                            "iva", "0.1300",
                            "moneda", "USD"))
                    .put(PROYECTOS + tulcan.proyecto() + "/parametros"));
            cola.encolar(() -> duplicar(john, tulcan.proyecto(), null, null));
            List<Response> r = cola.soltar();
            assertEquals(List.of(200, 201), r.stream().map(Response::statusCode).toList());
            List<String> editado = base.contenidoDeProyecto(tulcan.proyectoId());
            assertNotEquals(antes, editado);
            assertEquals(editado, base.contenidoDeProyecto(id(r.getLast())));
        }
    }

    /** Se copia la vigente, que aquí es la 2, y el proyecto que sale se puede terminar como cualquier otro. */
    @Test
    void la_estructura_se_puede_completar_hasta_el_total_original() {
        base.ejecutar("UPDATE presupuesto SET es_vigente = false WHERE id = " + lico.id());
        base.ejecutar("UPDATE presupuesto SET es_vigente = true, notas = 'Rebaja' WHERE version = 2 AND proyecto_id = "
                + lico.proyectoId());
        long segunda = base.version(ProyectosSembrados.LICO, 2).id();
        base.ejecutar("INSERT INTO firmante (proyecto_id, nombre, cargo, rol, orden) VALUES (" + lico.proyectoId()
                + ", 'Ada', 'Ingeniera', 'CONSOLIDADO', 1)");

        for (String token : List.of(john, admin)) {
            Response r = token.equals(john)
                    ? copiarEjemplo("ESTRUCTURA")
                    : duplicar(admin, lico.proyecto(), null, "ESTRUCTURA");
            r.then().statusCode(201);
            String proyecto = r.path("proyecto.id");
            long copia = id(r);
            assertEquals(
                    List.of("1|true||||0.000000"),
                    base.leer("SELECT concat(version, '|', es_vigente::text, '|', notas, '|', origen_id, '|', "
                            + "porcentaje_indirecto, '|', total) FROM presupuesto WHERE proyecto_id = " + copia));
            long nueva = numero("SELECT id FROM presupuesto WHERE proyecto_id = " + copia);
            assertEquals(soloPrecios(segunda), soloPrecios(nueva));
            assertEquals(
                    List.of("11|0.000000|0.000000"),
                    base.leer("SELECT concat_ws('|', count(*), max(cantidad), "
                            + "max(precio_total)) FROM rubro WHERE capitulo_id IN (SELECT id FROM capitulo WHERE presupuesto_id = "
                            + nueva + ")"));
            assertEquals(
                    List.of("0.000000"),
                    base.leer("SELECT DISTINCT total FROM capitulo WHERE presupuesto_id = " + nueva));
            assertEquals(
                    26,
                    numero("SELECT count(*) FROM insumo i JOIN base_insumos b ON b.id = i.base_id "
                            + "WHERE b.proyecto_id = " + copia));
            assertEquals(List.of(), firmantes(copia));

            // Sin cantidades no se exporta, y no hay cronograma.
            String presupuesto = "/api/v1/presupuestos/"
                    + base.leer("SELECT public_id FROM presupuesto WHERE id = " + nueva)
                            .getFirst();
            ObraApi.req(token).get(presupuesto + "/cronograma").then().statusCode(404);
            ObraApi.req(token)
                    .get(presupuesto + "/validacion")
                    .then()
                    .statusCode(200)
                    .body("exportable", equalTo(false))
                    .body("itemsCantidadCero", hasSize(11))
                    .body("itemsPuCero", hasSize(0));
            exportable(token, presupuesto, false);

            // El cronograma se puede crear antes o después de poner las cantidades, y recalcular no falla.
            boolean antes = token.equals(john);
            if (antes) crearCronograma(token, presupuesto);
            cambiarUnPrecio(token, proyecto);
            assertEquals(List.of("0.000000"), totales(token, proyecto));
            ponerCantidades(token, presupuesto, segunda);
            if (!antes) crearCronograma(token, presupuesto);
            exportable(token, presupuesto, true);
            assertEquals(
                    List.of("100.00000000"),
                    base.leer("SELECT sum(peso_ponderado) FROM actividad WHERE cronograma_id = "
                            + "(SELECT id FROM cronograma WHERE presupuesto_id = " + nueva + ")"));
            // Con el precio que tenía, sale el total de la versión copiada.
            deshacerPrecio(token, proyecto);
            assertEquals(List.of("567376.320000"), totales(token, proyecto));
            assertEquals(
                    List.of("100.00000000"),
                    base.leer("SELECT sum(v.value::numeric) FROM actividad t, "
                            + "jsonb_each_text(t.avance_por_periodo) v WHERE t.cronograma_id = (SELECT id FROM cronograma "
                            + "WHERE presupuesto_id = " + nueva + ")"));
        }
    }

    // ── Apoyo ────────────────────────────────────────────────────────────────────────────────────────

    /** Lo que la estructura debe conservar tal cual: APU con sus filas y costos, y capítulos y rubros sin importes. */
    private List<String> soloPrecios(long version) {
        return base.leer("SELECT concat_ws('|', a.codigo, a.descripcion, a.unidad, a.costo_directo, a.costo_indirecto, "
                + "a.costo_total, a.precio_unitario, s.tipo, s.subtotal, d.orden, d.descripcion, d.cantidad, d.rendimiento, "
                + "d.tarifa_jornal, d.precio_unitario_tarifa, d.costo_hora, d.costo, i.codigo, i.precio_unitario) "
                + "FROM apu a JOIN apu_seccion s ON s.apu_id = a.id LEFT JOIN apu_detalle d ON d.seccion_id = s.id "
                + "LEFT JOIN insumo i ON i.id = d.insumo_id WHERE a.presupuesto_id = " + version
                + " UNION ALL SELECT concat_ws('|', c.item, c.descripcion, c.orden, p.item, r.item, r.codigo, r.descripcion, "
                + "r.unidad, r.precio_unitario, a.codigo) FROM capitulo c LEFT JOIN capitulo p ON p.id = c.parent_id "
                + "LEFT JOIN rubro r ON r.capitulo_id = c.id LEFT JOIN apu a ON a.id = r.apu_id WHERE c.presupuesto_id = "
                + version + " ORDER BY 1");
    }

    private void ponerCantidades(String token, String presupuesto, long original) {
        String id = presupuesto.substring(presupuesto.lastIndexOf('/') + 1);
        for (String fila : base.leer("SELECT concat_ws('|', c.public_id, r.public_id, o.cantidad) FROM rubro r "
                + "JOIN capitulo c ON c.id = r.capitulo_id JOIN presupuesto p ON p.id = c.presupuesto_id "
                + "JOIN capitulo co ON co.presupuesto_id = " + original + " AND co.item = c.item "
                + "JOIN rubro o ON o.capitulo_id = co.id AND o.item = r.item WHERE p.public_id = '" + id + "'")) {
            String[] f = fila.split("\\|");
            ObraApi.req(token)
                    .body(Map.of("cantidad", f[2]))
                    .patch(presupuesto + "/capitulos/" + f[0] + "/rubros/" + f[1])
                    .then()
                    .statusCode(200);
        }
    }

    private static void crearCronograma(String token, String presupuesto) {
        ObraApi.req(token)
                .body(Map.of("unidadTiempo", "MES", "numeroPeriodos", 3))
                .post(presupuesto + "/cronograma")
                .then()
                .statusCode(201);
    }

    private static void exportable(String token, String presupuesto, boolean esperado) {
        String id = presupuesto.substring(presupuesto.lastIndexOf('/') + 1);
        for (String documento : esperado ? List.of("presupuesto", "cronograma") : List.of("presupuesto")) {
            ObraApi.req(token)
                    .get("/api/v1/documentos/" + documento + "/" + id + "/preflight?formato=pdf")
                    .then()
                    .statusCode(200)
                    .body("exportable", equalTo(esperado));
        }
    }

    private String[] insumoUsado(Object proyecto) {
        return base.leer("SELECT concat_ws('|', i.public_id, i.descripcion, i.unidad, c.precio_unitario) FROM insumo i "
                        + "JOIN base_insumos b ON b.id = i.base_id JOIN proyecto y ON y.id = b.proyecto_id "
                        + "JOIN insumo c ON c.id = i.insumo_central_id WHERE y.public_id = '" + proyecto
                        + "' AND i.id IN (SELECT insumo_id FROM apu_detalle) ORDER BY i.codigo")
                .getFirst()
                .split("\\|");
    }

    private void cambiarUnPrecio(String token, Object proyecto) {
        ponerPrecio(token, proyecto, "44.44");
    }

    private void deshacerPrecio(String token, Object proyecto) {
        ponerPrecio(token, proyecto, insumoUsado(proyecto)[3].replaceAll("0{1,4}$", ""));
    }

    private void ponerPrecio(String token, Object proyecto, String precio) {
        String[] i = insumoUsado(proyecto);
        ObraApi.req(token)
                .body(Map.of("descripcion", i[1], "unidad", i[2], "precioUnitario", precio))
                .put(PROYECTOS + proyecto + "/insumos/" + i[0])
                .then()
                .statusCode(200);
    }

    private Response copiarEjemplo(String contenido) {
        return ObraApi.req(john).body(cuerpo(null, contenido)).post(EJEMPLOS + lico.proyecto() + "/copias");
    }

    private static Response duplicar(String token, Object proyecto, String nombre, String contenido) {
        return ObraApi.req(token).body(cuerpo(nombre, contenido)).post(copias(proyecto));
    }

    private static Map<String, Object> cuerpo(String nombre, String contenido) {
        Map<String, Object> cuerpo = new LinkedHashMap<>();
        if (nombre != null) cuerpo.put("nombre", nombre);
        if (contenido != null) cuerpo.put("contenido", contenido);
        return cuerpo;
    }

    private static String copias(Object proyecto) {
        return PROYECTOS + proyecto + "/copias";
    }

    private List<String> firmantes(long proyecto) {
        return base.leer("SELECT concat_ws('|', nombre, cargo, rol, orden) FROM firmante WHERE proyecto_id = "
                + proyecto + " ORDER BY id");
    }

    private List<String> totales(String proyecto) {
        return totales(john, proyecto);
    }

    private static List<String> totales(String token, String proyecto) {
        JsonPath versiones = ObraApi.req(token)
                .get(PROYECTOS + proyecto + "/presupuestos")
                .then()
                .statusCode(200)
                .extract()
                .jsonPath();
        return versiones.getList("totalGeneral");
    }

    private long id(Response copia) {
        return numero("SELECT id FROM proyecto WHERE public_id = '" + copia.path("proyecto.id") + "'");
    }

    private long proyectos() {
        return numero("SELECT count(*) FROM proyecto");
    }

    private long numero(String sql) {
        return Long.parseLong(base.leer(sql).getFirst());
    }

    private static String entrar(String correo) {
        return given().contentType(JSON)
                .body(Map.of("email", correo, "password", CLAVE, "recordarSesion", false))
                .post("/api/v1/auth/login")
                .then()
                .statusCode(200)
                .extract()
                .path("accessToken");
    }
}
