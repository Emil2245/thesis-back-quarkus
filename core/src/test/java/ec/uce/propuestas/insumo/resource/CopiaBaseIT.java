package ec.uce.propuestas.insumo.resource;

import static io.restassured.RestAssured.given;
import static io.restassured.http.ContentType.JSON;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import ec.uce.propuestas.support.ColaDeBloqueos;
import ec.uce.propuestas.support.CuentasDePrueba;
import ec.uce.propuestas.support.ObraApi;
import ec.uce.propuestas.support.ProyectosSembrados;
import io.quarkus.test.junit.QuarkusTest;
import io.restassured.response.Response;
import jakarta.inject.Inject;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.stream.Stream;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Plan 061: copiar una base entera a un proyecto. Qué entra, qué se omite, qué se cuenta y qué pasa a la vez. */
@QuarkusTest
class CopiaBaseIT {

    @Inject
    DataSource ds;

    ProyectosSembrados base;
    String john;
    long johnId;

    @BeforeEach
    void migrar() {
        base = ProyectosSembrados.vacia(ds);
        CuentasDePrueba.crear(ds);
        johnId = numero("SELECT id FROM usuario WHERE email = '" + CuentasDePrueba.JOHN + "'");
        john = token(CuentasDePrueba.JOHN, "User123123");
    }

    /** Las dos fuentes reconocen lo mismo: una base personal no tiene enlaces, solo la identidad. */
    @Test
    void dice_cuales_estaban_y_cuales_entraron_con_otro_codigo() {
        for (String fuente : List.of("CENTRAL", "PERSONAL")) {
            long origen =
                    base(fuente, "X|Cemento", "X (2)|Cal", "A-1|ARENA  fina", "G-1|Grava", "C-1|Clavo", "C-2|Clavo");
            // Dos gravas: no se sabe cuál es la de la base, así que entra la suya.
            long obra = proyecto("X|Ladrillo", "M-9|Arena fina", "M-10|Grava", "M-11|Grava");
            base.ejecutar("UPDATE insumo SET precio_unitario = 7.77 WHERE codigo = 'M-9'");

            Map<String, Object> primera = copiada(obra, fuente, origen);

            assertEquals(
                    Map.of(
                            "copiados",
                            5,
                            "omitidos",
                            List.of("A-1"),
                            "copiadosConOtroCodigo",
                            List.of(otro("X", "X (2)", "Cemento"), otro("X (2)", "X (3)", "Cal")),
                            "omitidosConOtroCodigo",
                            List.of(otro("A-1", "M-9", "Arena fina"))),
                    primera);
            List<String> insumos = List.of(
                    "X|Ladrillo|1.000000",
                    "M-9|Arena fina|7.770000",
                    "M-10|Grava|1.000000",
                    "M-11|Grava|1.000000",
                    "X (2)|Cemento|1.000000",
                    "X (3)|Cal|1.000000",
                    "G-1|Grava|1.000000",
                    "C-1|Clavo|1.000000",
                    "C-2|Clavo|1.000000");
            assertEquals(insumos, insumos(obra));

            assertEquals(
                    Map.of(
                            "copiados",
                            0,
                            "omitidos",
                            List.of("X", "X (2)", "A-1", "G-1", "C-1", "C-2"),
                            "copiadosConOtroCodigo",
                            List.of(),
                            "omitidosConOtroCodigo",
                            List.of(
                                    otro("X", "X (2)", "Cemento"),
                                    otro("X (2)", "X (3)", "Cal"),
                                    otro("A-1", "M-9", "Arena fina"))),
                    copiada(obra, fuente, origen));
            assertEquals(insumos, insumos(obra));
        }
    }

    /** El segundo tubo encuentra el código que acaba de tomar el primero, que es igual: no es que ya estuviera. */
    @Test
    void dos_iguales_de_la_misma_base_entran_los_dos_aunque_cambien_de_codigo() {
        long obra = proyecto("P|Codo");
        Map<String, Object> r = copiada(obra, "CENTRAL", base("CENTRAL", "P|Tubo", "P (2)|Tubo"));
        assertEquals(2, r.get("copiados"));
        assertEquals(List.of("P|Codo|1.000000", "P (2)|Tubo|1.000000", "P (3)|Tubo|1.000000"), insumos(obra));
    }

    /** El documento distingue los dos aditivos: tener uno no es tener el otro. Los de otra base sí son el mismo. */
    @Test
    void tener_un_insumo_de_la_base_no_deja_fuera_a_su_igual() {
        long origen = base("CENTRAL", "A|Aditivo", "B|Aditivo");
        long conLosDos = proyecto();
        copiada(conLosDos, "CENTRAL", origen);
        for (var fuente : Map.of("CENTRAL", origen, "PROYECTO", conLosDos).entrySet()) {
            long obra = proyecto("B|Aditivo");
            base.ejecutar(
                    "UPDATE insumo SET insumo_central_id = (SELECT id FROM insumo WHERE codigo = 'B' AND base_id = "
                            + origen + ") WHERE base_id = (SELECT id FROM base_insumos WHERE proyecto_id = " + obra
                            + ")");
            assertEquals(
                    List.of("Z"),
                    copiada(obra, "CENTRAL", base("CENTRAL", "Z|Aditivo")).get("omitidos"));

            assertEquals(
                    List.of("B"),
                    copiada(obra, fuente.getKey(), fuente.getValue()).get("omitidos"));
            assertEquals(0, copiada(obra, fuente.getKey(), fuente.getValue()).get("copiados"));
            assertEquals(List.of("B|Aditivo|1.000000", "A|Aditivo|1.000000"), insumos(obra), fuente.getKey());
        }
    }

    /** Al revés que el anterior: los dos iguales están en la base, y omitir uno perdería su precio. */
    @Test
    void de_dos_iguales_en_la_base_entra_el_que_el_proyecto_no_tiene() {
        for (String fuente : List.of("CENTRAL", "PERSONAL")) {
            long origen = base(fuente, "A|Aditivo", "B|Aditivo", "C|Cal");
            base.ejecutar("UPDATE insumo SET precio_unitario = 9.9 WHERE codigo = 'B' AND base_id = " + origen);
            long conUno = proyecto("A|Aditivo", "Z|Cal");
            long conOtroCodigo = proyecto("Z|Aditivo", "Y|Cal");

            assertEquals(List.of("A", "C"), copiada(conUno, fuente, origen).get("omitidos"));
            assertEquals(List.of("C"), copiada(conOtroCodigo, fuente, origen).get("omitidos"));

            for (long obra : List.of(conUno, conOtroCodigo)) {
                assertEquals(0, copiada(obra, fuente, origen).get("copiados"));
            }
            assertEquals(List.of("A|Aditivo|1.000000", "Z|Cal|1.000000", "B|Aditivo|9.900000"), insumos(conUno));
            assertEquals(
                    List.of("Z|Aditivo|1.000000", "Y|Cal|1.000000", "A|Aditivo|1.000000", "B|Aditivo|9.900000"),
                    insumos(conOtroCodigo));
        }
    }

    /** «A (2)» del proyecto es el «A (2)» de la base, no también el «A», que tiene otro precio. */
    @Test
    void un_insumo_del_proyecto_no_deja_fuera_a_dos_de_la_base() {
        for (String fuente : List.of("CENTRAL", "PERSONAL")) {
            long origen = base(fuente, "A|Aditivo", "A (2)|Aditivo");
            base.ejecutar("UPDATE insumo SET precio_unitario = 9.9 WHERE codigo = 'A' AND base_id = " + origen);
            long obra = proyecto("A (2)|Aditivo");
            long conSuCodigoOcupado = proyecto("A|Codo", "A (2)|Aditivo");

            for (long una : List.of(obra, conSuCodigoOcupado)) {
                assertEquals(List.of("A (2)"), copiada(una, fuente, origen).get("omitidos"));
                assertEquals(0, copiada(una, fuente, origen).get("copiados"));
            }
            assertEquals(List.of("A (2)|Aditivo|1.000000", "A|Aditivo|9.900000"), insumos(obra));
            assertEquals(
                    List.of("A|Codo|1.000000", "A (2)|Aditivo|1.000000", "A (3)|Aditivo|9.900000"),
                    insumos(conSuCodigoOcupado));
        }
    }

    /** Solo uno de los dos iguales de la base central llegó al proyecto que se copia; el otro proyecto tiene el otro. */
    @Test
    void el_de_otro_proyecto_no_se_confunde_con_su_igual() {
        long central = base("CENTRAL", "A|Aditivo", "B|Aditivo");
        long origen = proyecto();
        copiada(origen, "CENTRAL", central);
        base.ejecutar("DELETE FROM insumo WHERE codigo = 'B' AND base_id = " + baseDe(origen));
        long obra = proyecto();
        copiada(obra, "CENTRAL", central);
        base.ejecutar("DELETE FROM insumo WHERE codigo = 'A' AND base_id = " + baseDe(obra));

        assertEquals(1, copiada(obra, "PROYECTO", origen).get("copiados"));
        assertEquals(List.of("B|Aditivo|1.000000", "A|Aditivo|1.000000"), insumos(obra));
    }

    /** Sin bloquear antes la base, quien la borra y quien la copia se esperan el uno al otro por sus insumos. */
    @Test
    void la_copia_espera_a_la_base_antes_de_bloquear_sus_insumos() throws Exception {
        long origen = base("CENTRAL", "X|Cemento", "Y|Cal");
        long obra = proyecto();
        try (ColaDeBloqueos cola = ColaDeBloqueos.retener(ds, "base_insumos", publico("base_insumos", origen))) {
            cola.encolar(() -> copiar(obra, "CENTRAL", origen));
            assertFalse(cola.hayBloqueadas("insumo", "base_id = " + origen));
            assertEquals(200, cola.soltar().getFirst().statusCode());
        }
        assertEquals(List.of("X|Cemento|1.000000", "Y|Cal|1.000000"), insumos(obra));
    }

    /** Borrar la base quita el enlace de los insumos copiados, y otra operación puede tenerlos y esperar a la base. */
    @Test
    void si_borrar_una_base_se_cruza_con_otra_operacion_pide_intentarlo_de_nuevo() throws Exception {
        long origen = base("CENTRAL", "X|Cemento");
        copiada(proyecto(), "CENTRAL", origen);
        base.ejecutar("UPDATE base_insumos SET archivada = true WHERE id = " + origen);
        String admin = token(CuentasDePrueba.ADMIN, "admin");
        Callable<Response> borrar =
                () -> ObraApi.req(admin).delete("/api/v1/admin/bases-centrales/" + publico("base_insumos", origen));

        Response r = ColaDeBloqueos.interbloqueada(
                ds,
                "UPDATE insumo SET precio_unitario = 2 WHERE insumo_central_id IS NOT NULL",
                "SELECT 1 FROM insumo WHERE base_id = " + origen + " FOR KEY SHARE",
                borrar);
        assertEquals(409, r.statusCode());
        assertEquals("operacion-simultanea", r.path("codigo"));
        assertEquals(204, borrar.call().statusCode());
    }

    @Test
    void dos_copias_a_la_vez_no_eligen_el_mismo_codigo() throws Exception {
        long una = base("CENTRAL", "X|Cemento");
        long otra = base("CENTRAL", "X|Cal");
        long obra = proyecto("X|Ladrillo");
        try (ColaDeBloqueos cola = ColaDeBloqueos.retener(ds, "proyecto", publico("proyecto", obra))) {
            cola.encolar(() -> copiar(obra, "CENTRAL", una));
            cola.encolar(() -> copiar(obra, "CENTRAL", otra));
            assertEquals(
                    List.of(200, 200),
                    cola.soltar().stream().map(Response::statusCode).toList());
        }
        assertEquals(List.of("X|Ladrillo|1.000000", "X (2)|Cemento|1.000000", "X (3)|Cal|1.000000"), insumos(obra));
    }

    @Test
    void si_estan_borrando_un_insumo_central_entran_los_demas() throws Exception {
        long origen = base("CENTRAL", "X|Cemento", "Y|Cal");
        long obra = proyecto();
        Response r = mientrasSeBorra("insumo WHERE codigo = 'X'", obra, "CENTRAL", origen);
        r.then().statusCode(200);
        assertEquals(1, r.<Integer>path("copiados"));
        assertEquals(List.of("Y|Cal|1.000000"), insumos(obra));
    }

    @Test
    void si_estan_borrando_la_base_central_es_un_404() throws Exception {
        long origen = base("CENTRAL", "X|Cemento", "Y|Cal");
        long obra = proyecto();
        Response r = mientrasSeBorra("base_insumos WHERE id = " + origen, obra, "CENTRAL", origen);
        r.then().statusCode(404);
        assertEquals("no-encontrado", r.path("codigo"));
        assertEquals(List.of(), insumos(obra));
    }

    /** Lo que se copia de otro proyecto no se pierde porque se borre el central del que vino. */
    @Test
    void si_estan_borrando_el_central_de_otro_proyecto_entra_sin_enlace() throws Exception {
        long central = base("CENTRAL", "X|Cemento", "Y|Cal");
        long origen = proyecto();
        copiada(origen, "CENTRAL", central);
        long obra = proyecto();

        Response r = mientrasSeBorra("insumo WHERE codigo = 'X' AND base_id = " + central, obra, "PROYECTO", origen);

        r.then().statusCode(200);
        assertEquals(List.of("X|Cemento|1.000000", "Y|Cal|1.000000"), insumos(obra));
        assertEquals(
                List.of("Y"),
                base.leer("SELECT i.codigo FROM insumo i JOIN base_insumos b ON b.id = i.base_id "
                        + "WHERE i.insumo_central_id IS NOT NULL AND b.proyecto_id = " + obra));
    }

    // ── Apoyo ────────────────────────────────────────────────────────────────────────────────────────

    /** La copia mientras se borra lo que se está copiando. */
    private Response mientrasSeBorra(String que, long obra, String fuente, long origen) throws Exception {
        return base.mientrasSeBorra(que, () -> copiar(obra, fuente, origen));
    }

    private Map<String, Object> copiada(long obra, String fuente, long origen) {
        return copiar(obra, fuente, origen).then().statusCode(200).extract().path("");
    }

    private static String token(String email, String clave) {
        return given().contentType(JSON)
                .body(Map.of("email", email, "password", clave, "recordarSesion", false))
                .post("/api/v1/auth/login")
                .then()
                .statusCode(200)
                .extract()
                .path("accessToken");
    }

    private long baseDe(long obra) {
        return numero("SELECT id FROM base_insumos WHERE proyecto_id = " + obra);
    }

    /** @param origen id de la base o, si la fuente es PROYECTO, del proyecto */
    private Response copiar(long obra, String fuente, long origen) {
        String tabla = fuente.equals("PROYECTO") ? "proyecto" : "base_insumos";
        return ObraApi.req(john)
                .body(Map.of("fuenteTipo", fuente, "baseId", publico(tabla, origen)))
                .post("/api/v1/proyectos/" + publico("proyecto", obra) + "/insumos/copiar");
    }

    private static Map<String, String> otro(String enLaBase, String enElProyecto, String descripcion) {
        return Map.of("codigoBase", enLaBase, "codigoProyecto", enElProyecto, "descripcion", descripcion);
    }

    /** @param insumos {@code código|descripción}; son materiales a 1.00 la unidad */
    private long base(String tipo, String... insumos) {
        return conInsumos(
                "INSERT INTO base_insumos (nombre, tipo, usuario_id) VALUES ('Base', '" + tipo + "', "
                        + (tipo.equals("PERSONAL") ? johnId : "NULL") + ") RETURNING id",
                insumos);
    }

    private long proyecto(String... insumos) {
        long obra = numero("INSERT INTO proyecto (usuario_id, nombre_proyecto, anio, direccion_institucional) VALUES ("
                + johnId + ", 'Obra', 2026, 'UCE') RETURNING id");
        conInsumos(
                "INSERT INTO base_insumos (nombre, tipo, proyecto_id) VALUES ('Base', 'PROYECTO', " + obra
                        + ") RETURNING id",
                insumos);
        return obra;
    }

    private long conInsumos(String altaDeLaBase, String... insumos) {
        long id = numero(altaDeLaBase);
        Stream.of(insumos)
                .map(i -> i.split("\\|"))
                .forEach(i -> base.ejecutar(
                        "INSERT INTO insumo (base_id, codigo, tipo, descripcion, unidad, precio_unitario) VALUES (" + id
                                + ", '" + i[0] + "', 'MATERIAL', '" + i[1] + "', 'u', 1)"));
        return id;
    }

    private List<String> insumos(long obra) {
        return base.leer("SELECT concat_ws('|', i.codigo, i.descripcion, i.precio_unitario) FROM insumo i "
                + "JOIN base_insumos b ON b.id = i.base_id WHERE b.proyecto_id = " + obra + " ORDER BY i.id");
    }

    private String publico(String tabla, long id) {
        return base.leer("SELECT public_id FROM " + tabla + " WHERE id = " + id).getFirst();
    }

    private long numero(String sql) {
        return Long.parseLong(base.leer(sql).getFirst());
    }
}
