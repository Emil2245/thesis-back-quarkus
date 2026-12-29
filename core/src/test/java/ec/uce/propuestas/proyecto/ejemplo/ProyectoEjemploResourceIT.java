package ec.uce.propuestas.proyecto.ejemplo;

import static io.restassured.RestAssured.given;
import static io.restassured.http.ContentType.JSON;
import static org.hamcrest.Matchers.equalTo;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

import ec.uce.propuestas.support.ColaDeBloqueos;
import ec.uce.propuestas.support.ObraApi;
import ec.uce.propuestas.support.ProyectosSembrados;
import ec.uce.propuestas.support.ProyectosSembrados.Version;
import io.quarkus.test.junit.QuarkusTest;
import io.restassured.path.json.JsonPath;
import io.restassured.response.Response;
import io.restassured.response.ValidatableResponse;
import jakarta.inject.Inject;
import java.util.List;
import java.util.Map;
import java.util.Set;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Plan 055: quién ve, marca y copia los proyectos de ejemplo, y qué le pasa a cada uno después. */
@QuarkusTest
class ProyectoEjemploResourceIT {

    private static final String EJEMPLOS = "/api/v1/proyectos-ejemplo";
    private static final String PROYECTOS = "/api/v1/proyectos/";
    private static final String NO_EXISTE = "0192f6c4-7c8a-7000-8000-000000000999";

    /** La de las cuentas de demostración que traen las migraciones. */
    private static final String CLAVE = "User123123";

    @Inject
    DataSource ds;

    ProyectosSembrados base;
    Version lico;
    String admin;
    String john;
    String ana;

    @BeforeEach
    void migrar() {
        base = ProyectosSembrados.migrar(ds);
        lico = base.version(ProyectosSembrados.LICO, 1);
        base.ejecutar("UPDATE usuario SET password_hash = "
                + "(SELECT password_hash FROM usuario WHERE email = 'john@uce.edu.ec')");
        admin = entrar(ProyectosSembrados.ADMIN);
        john = entrar("john@uce.edu.ec");
        ana = entrar("ana@gmail.com");
    }

    @Test
    void la_lista_es_una_ficha_sin_datos_del_dueno() {
        base.ejecutar("UPDATE presupuesto SET es_vigente = false WHERE id = " + lico.id());
        base.ejecutar("UPDATE presupuesto SET es_vigente = true WHERE proyecto_id = " + lico.proyectoId()
                + " AND version = 2");
        List<Map<String, Object>> fichas = fichas(john);

        assertEquals(2, fichas.size());
        Map<String, Object> ficha = ficha(fichas, lico);
        assertEquals(
                Set.of(
                        "id",
                        "nombreProyecto",
                        "codigo",
                        "descripcion",
                        "totalGeneral",
                        "numeroApus",
                        "numeroVersiones",
                        "duracion",
                        "duracionUnidad"),
                ficha.keySet());
        assertEquals("567376.320000", ficha.get("totalGeneral"));
        assertEquals(11, ficha.get("numeroApus"));
        assertEquals(2, ficha.get("numeroVersiones"));
        assertEquals(
                base.leer("SELECT numero_periodos || ' ' || unidad_tiempo FROM cronograma k JOIN presupuesto p "
                                + "ON p.id = k.presupuesto_id WHERE p.es_vigente AND p.proyecto_id = "
                                + lico.proyectoId())
                        .getFirst(),
                ficha.get("duracion") + " " + ficha.get("duracionUnidad"));
        assertEquals(fichas, fichas(admin));
        given().get(EJEMPLOS).then().statusCode(401);
        given().contentType(JSON).post(copias(lico.proyecto())).then().statusCode(401);
    }

    /** Sin cronograma, la duración es el plazo del proyecto. */
    @Test
    void la_duracion_sale_del_plazo_si_no_hay_cronograma() {
        base.ejecutar("DELETE FROM cronograma WHERE presupuesto_id = " + lico.id());
        base.ejecutar(
                "UPDATE proyecto SET plazo_ejecucion = 7, plazo_unidad = 'SEMANA' WHERE id = " + lico.proyectoId());
        Map<String, Object> ficha = ficha(fichas(john), lico);
        assertEquals("7 SEMANA", ficha.get("duracion") + " " + ficha.get("duracionUnidad"));
    }

    @Test
    void cualquiera_copia_un_ejemplo_y_la_copia_es_solo_suya() {
        String copia = copiar(john, "Mi obra").statusCode(201).extract().path("proyecto.id");

        JsonPath leida = leer(john, PROYECTOS + copia);
        assertEquals("Mi obra", leida.getString("nombreProyecto"));
        assertEquals("BORRADOR", leida.getString("estado"));
        assertFalse(leida.getBoolean("disponibleParaCopiar"));
        assertEquals(
                List.of("false|567376.320000", "true|603591.860000"),
                leer(john, PROYECTOS + copia + "/presupuestos").getList("", Map.class).stream()
                        .map(v -> v.get("esVigente") + "|" + v.get("totalGeneral"))
                        .toList());
        for (String otro : List.of(ana, admin)) {
            ObraApi.req(otro).get(PROYECTOS + copia).then().statusCode(404);
        }
        // Copiar no abre el original.
        for (String ruta : List.of("", "/presupuestos", "/insumos", "/parametros", "/firmantes")) {
            ObraApi.req(john).get(PROYECTOS + lico.proyecto() + ruta).then().statusCode(404);
        }
        ObraApi.req(john).get("/api/v1/presupuestos/" + lico.publicId()).then().statusCode(404);
        ObraApi.req(john).delete(PROYECTOS + lico.proyecto()).then().statusCode(404);
        ObraApi.req(john)
                .body(Map.of("nombreProyecto", "X", "direccionInstitucional", "Y"))
                .put(PROYECTOS + lico.proyecto())
                .then()
                .statusCode(404);

        assertEquals(
                List.of(lico.proyecto() + "|" + copia + "|" + copia + "|ejemplo|TODO|0"),
                base.leer("SELECT concat_ws('|', detalle->>'proyectoOrigenId', detalle->>'proyectoDuplicadoId', "
                        + "entidad_public_id, detalle->>'origen', detalle->>'contenido', "
                        + "detalle->>'preciosActualizados') FROM log_actividad WHERE evento = 'proyecto.duplicado'"));
        String nombre = base.leer("SELECT nombre_proyecto FROM proyecto WHERE id = " + lico.proyectoId())
                .getFirst();
        copiar(ana, "   ").statusCode(201).body("proyecto.nombreProyecto", equalTo(nombre));
        pedirCopia(admin, null, lico.proyecto())
                .then()
                .statusCode(201)
                .body("proyecto.nombreProyecto", equalTo(nombre));
        copiar(john, "x".repeat(201)).statusCode(400);
        copiar(john, "Mi\u0000obra").statusCode(400).body("codigo", equalTo("validacion"));
        pedirCopia(john, null, "no-es-uuid").then().statusCode(400);
        ObraApi.req(john).post(copias(lico.proyecto())).then().statusCode(400); // el cuerpo va siempre, aunque sea {}
    }

    @Test
    void solo_se_copia_lo_marcado_de_un_administrador_activo() {
        String propio = base.version(ProyectosSembrados.TULCAN, 1).proyecto().toString();
        String respuesta = pedirCopia(john, null, NO_EXISTE)
                .then()
                .statusCode(404)
                .extract()
                .asString();
        noSeCopia(john, propio, respuesta); // propio y sin marcar
        noSeCopia(ana, propio, respuesta); // ajeno y sin marcar

        marcar(admin, lico.proyecto(), false).then().statusCode(200).body("disponibleParaCopiar", equalTo(false));
        noSeCopia(john, lico.proyecto(), respuesta);
        noSeCopia(admin, lico.proyecto(), respuesta);
        marcar(admin, lico.proyecto(), true).then().statusCode(200).body("disponibleParaCopiar", equalTo(true));
        copiar(john, null).statusCode(201);

        for (String dueno : List.of("activo = false", "activo = true, rol = 'USUARIO'")) {
            base.ejecutar("UPDATE usuario SET " + dueno + " WHERE email = '" + ProyectosSembrados.ADMIN + "'");
            assertEquals(List.of(), fichas(john), dueno);
            noSeCopia(john, lico.proyecto(), respuesta);
        }
        // Una marca en el proyecto de un usuario normal no vale nada.
        base.ejecutar("UPDATE proyecto SET disponible_para_copiar = true WHERE public_id = '" + propio + "'");
        assertEquals(List.of(), fichas(john));
        noSeCopia(ana, propio, respuesta);
    }

    @Test
    void solo_un_administrador_marca_y_solo_lo_suyo() {
        String deJohn = base.version(ProyectosSembrados.TULCAN, 1).proyecto().toString();
        marcar(john, deJohn, true).then().statusCode(403);
        marcar(john, lico.proyecto(), false).then().statusCode(403);
        marcar(admin, deJohn, true).then().statusCode(404);
        marcar(admin, NO_EXISTE, true).then().statusCode(404);
        base.ejecutar("UPDATE usuario SET rol = 'SUPER_ADMIN' WHERE email = 'john@uce.edu.ec'");
        marcar(entrar("john@uce.edu.ec"), lico.proyecto(), false).then().statusCode(404);
        String ruta = PROYECTOS + lico.proyecto() + "/disponible-para-copiar";
        ObraApi.req(admin).body("{}").put(ruta).then().statusCode(400);
        ObraApi.req(admin).put(ruta).then().statusCode(400);
        assertEquals(2, fichas(john).size());
        // Editar los datos del proyecto no toca la marca.
        ObraApi.req(admin)
                .body(Map.of("nombreProyecto", "Renombrado", "direccionInstitucional", "UPEC"))
                .put(PROYECTOS + lico.proyecto())
                .then()
                .statusCode(200)
                .body("disponibleParaCopiar", equalTo(true));
    }

    /** Plan 064. El estado es una etiqueta: ni quita el ejemplo de la lista ni cambia nada de lo demás. */
    @Test
    void un_ejemplo_finalizado_se_sigue_copiando_y_la_copia_nace_en_borrador() {
        String fechas =
                "SELECT concat_ws('|', i.id, i.updated_at) FROM insumo i JOIN base_insumos b ON b.id = i.base_id "
                        + "WHERE b.proyecto_id = " + lico.proyectoId() + " ORDER BY i.id";
        String cronograma = "/api/v1/presupuestos/" + lico.publicId() + "/cronograma";
        List<String> contenido = base.contenidoDeProyecto(lico.proyectoId());
        List<String> precios = base.leer(fechas);
        String plan = ObraApi.req(admin).get(cronograma).asString();
        Map<String, Object> cuerpo = leer(admin, PROYECTOS + lico.proyecto()).getMap("");
        cuerpo.put("estado", "FINALIZADO");

        ObraApi.req(admin)
                .body(cuerpo)
                .put(PROYECTOS + lico.proyecto())
                .then()
                .statusCode(200)
                .body("estado", equalTo("FINALIZADO"));

        assertEquals(contenido, base.contenidoDeProyecto(lico.proyectoId()));
        assertEquals(precios, base.leer(fechas));
        ObraApi.req(admin).get(cronograma).then().statusCode(200).body(equalTo(plan));
        ficha(fichas(john), lico);
        copiar(john, null).statusCode(201).body("proyecto.estado", equalTo("BORRADOR"));
        ObraApi.req(admin)
                .get("/api/v1/documentos/presupuesto/" + lico.publicId() + "/preflight?formato=pdf")
                .then()
                .statusCode(200)
                .body("exportable", equalTo(true));
    }

    @Test
    void la_copia_y_el_original_no_se_afectan() {
        String copia = copiar(john, null).statusCode(201).extract().path("proyecto.id");
        long copiaId = Long.parseLong(base.leer("SELECT id FROM proyecto WHERE public_id = '" + copia + "'")
                .getFirst());
        List<String> original = base.contenidoDeProyecto(lico.proyectoId());

        subirPrecios(john, copia);
        assertNotEquals("603591.860000", vigente(john, copia).get("totalGeneral"));
        String presupuesto = (String) vigente(john, copia).get("presupuestoId");
        for (String documento : List.of("presupuesto", "apus", "cronograma")) {
            ObraApi.req(john)
                    .get("/api/v1/documentos/" + documento + "/" + presupuesto + "/preflight?formato=pdf")
                    .then()
                    .statusCode(200)
                    .body("exportable", equalTo(true));
        }
        assertEquals(original, base.contenidoDeProyecto(lico.proyectoId()));

        List<String> editada = base.contenidoDeProyecto(copiaId);
        subirPrecios(admin, lico.proyecto().toString());
        assertNotEquals(original, base.contenidoDeProyecto(lico.proyectoId()));
        assertEquals(editada, base.contenidoDeProyecto(copiaId));

        original = base.contenidoDeProyecto(lico.proyectoId());
        ObraApi.req(john).delete(PROYECTOS + copia).then().statusCode(204);
        assertEquals(original, base.contenidoDeProyecto(lico.proyectoId()));

        String segunda = copiar(john, null).statusCode(201).extract().path("proyecto.id");
        base.ejecutar("UPDATE proyecto SET estado = 'BORRADOR' WHERE id = " + lico.proyectoId());
        ObraApi.req(admin).delete(PROYECTOS + lico.proyecto()).then().statusCode(204);
        assertEquals(
                2, leer(john, PROYECTOS + segunda + "/presupuestos").getList("").size());
        copiar(john, null).statusCode(404);
    }

    /** Las copias comparten el bloqueo del original: se hacen a la vez y ninguna edición se cuela en medio. */
    @Test
    void dos_usuarios_copian_a_la_vez_y_la_edicion_espera() throws Exception {
        List<String> original = base.contenidoDeProyecto(lico.proyectoId());
        try (ColaDeBloqueos cola =
                ColaDeBloqueos.retener(ds, "presupuesto", lico.publicId().toString())) {
            cola.encolar(() -> pedirCopia(john, null, lico.proyecto()));
            cola.encolar(() -> pedirCopia(ana, null, lico.proyecto()));
            cola.encolar(() -> marcar(admin, lico.proyecto(), false));
            List<Response> respuestas = cola.soltar();
            assertEquals(
                    List.of(201, 201, 200),
                    respuestas.stream().map(Response::statusCode).toList());
            for (Response copia : respuestas.subList(0, 2)) {
                assertEquals(
                        original,
                        base.contenidoDeProyecto(Long.parseLong(base.leer(
                                        "SELECT id FROM proyecto WHERE public_id = '" + copia.path("proyecto.id") + "'")
                                .getFirst())));
            }
        }
        copiar(john, null).statusCode(404);
    }

    /** Si lo retiran mientras la copia espera, se vuelve a mirar la marca. */
    @Test
    void retirarlo_mientras_una_copia_espera_es_un_404() throws Exception {
        try (ColaDeBloqueos cola =
                ColaDeBloqueos.retener(ds, "proyecto", lico.proyecto().toString())) {
            cola.encolar(() -> marcar(admin, lico.proyecto(), false));
            cola.encolar(() -> pedirCopia(john, null, lico.proyecto()));
            assertEquals(
                    List.of(200, 404),
                    cola.soltar().stream().map(Response::statusCode).toList());
        }
    }

    private void noSeCopia(String token, Object proyecto, String respuesta) {
        long antes = Long.parseLong(base.leer("SELECT count(*) FROM proyecto").getFirst());
        assertEquals(
                respuesta,
                pedirCopia(token, null, proyecto)
                        .then()
                        .statusCode(404)
                        .extract()
                        .asString());
        assertEquals(
                antes, Long.parseLong(base.leer("SELECT count(*) FROM proyecto").getFirst()));
    }

    /** Sube todos los precios y recalcula por la API, como cuando se cambia un insumo. */
    private void subirPrecios(String token, String proyecto) {
        for (Map<String, Object> i :
                leer(token, PROYECTOS + proyecto + "/insumos?size=100").<Map<String, Object>>getList("items")) {
            ObraApi.req(token)
                    .body(Map.of(
                            "descripcion", i.get("descripcion"), "unidad", i.get("unidad"), "precioUnitario", "99"))
                    .put(PROYECTOS + proyecto + "/insumos/" + i.get("id"))
                    .then()
                    .statusCode(200);
        }
    }

    private static Map<String, Object> vigente(String token, String proyecto) {
        return leer(token, PROYECTOS + proyecto + "/presupuestos").getMap("find { it.esVigente }");
    }

    private ValidatableResponse copiar(String token, String nombre) {
        return pedirCopia(token, nombre, lico.proyecto()).then();
    }

    private static Response pedirCopia(String token, String nombre, Object proyecto) {
        return ObraApi.req(token)
                .body(nombre == null ? Map.of() : Map.of("nombre", nombre))
                .post(copias(proyecto));
    }

    private static Response marcar(String token, Object proyecto, boolean disponible) {
        return ObraApi.req(token)
                .body(Map.of("disponible", disponible))
                .put(PROYECTOS + proyecto + "/disponible-para-copiar");
    }

    private static String copias(Object proyecto) {
        return EJEMPLOS + "/" + proyecto + "/copias";
    }

    private static List<Map<String, Object>> fichas(String token) {
        return leer(token, EJEMPLOS).getList("");
    }

    private static Map<String, Object> ficha(List<Map<String, Object>> fichas, Version v) {
        return fichas.stream()
                .filter(f -> f.get("id").equals(v.proyecto().toString()))
                .findFirst()
                .orElseThrow();
    }

    private static JsonPath leer(String token, String ruta) {
        return ObraApi.req(token).get(ruta).then().statusCode(200).extract().jsonPath();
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
