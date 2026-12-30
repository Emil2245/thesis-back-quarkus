package ec.uce.propuestas.insumo.resource;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.equalTo;
import static org.junit.jupiter.api.Assertions.assertEquals;

import ec.uce.propuestas.support.ColaDeBloqueos;
import ec.uce.propuestas.support.CuentasDePrueba;
import ec.uce.propuestas.support.ObraApi;
import ec.uce.propuestas.support.ProyectosSembrados;
import ec.uce.propuestas.usuario.auth.RecordingEnviadorCorreo;
import io.quarkus.test.junit.QuarkusTest;
import io.restassured.response.Response;
import jakarta.inject.Inject;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Plan 066: el código de un insumo se puede cambiar siempre; el tipo, solo si nada lo usa. */
@QuarkusTest
class CambiarCodigoYTipoIT {

    @Inject
    DataSource ds;

    @Inject
    RecordingEnviadorCorreo mailbox;

    ProyectosSembrados base;
    ObraApi obra;
    String ruta;

    @BeforeEach
    void crearObra() {
        base = ProyectosSembrados.vacia(ds);
        CuentasDePrueba.crear(ds);
        mailbox.clear();
        obra = ObraApi.nueva(mailbox, "codigo-y-tipo@ex.com");
        ruta = "/api/v1/proyectos/" + obra.proyectoId + "/insumos";
    }

    // ── Código ───────────────────────────────────────────────────────────────────────────────────────

    @Test
    void el_codigo_se_cambia_en_uso_y_no_toca_importes_ni_la_fecha_del_precio() {
        String apu = obra.apu("A-1");
        String cemento = obra.insumo("CEM", "MATERIAL", "8.50");
        obra.fila(apu, "MATERIAL", cemento, "2", null);
        obra.rubro(obra.capitulo("Obra"), apu, "10");
        String filas = "SELECT to_jsonb(d)::text FROM apu_detalle d ORDER BY id";
        String totales = "SELECT costo_total::text FROM apu UNION ALL SELECT total::text FROM presupuesto";
        String fecha = "SELECT updated_at::text FROM insumo WHERE codigo LIKE 'CEM%'";
        List<String> antes = base.leer(filas);
        List<String> totalesAntes = base.leer(totales);
        List<String> fechaAntes = base.leer(fecha);

        editar(cemento, cuerpo("CEM-01", null, "Insumo CEM", "kg"))
                .then()
                .statusCode(200)
                .body("codigo", equalTo("CEM-01"))
                .body("tipo", equalTo("MATERIAL"));

        assertEquals(antes, base.leer(filas));
        assertEquals(totalesAntes, base.leer(totales));
        assertEquals(fechaAntes, base.leer(fecha));
        // Sin código ni tipo, como los clientes de antes, los dos se conservan.
        editar(cemento, cambio(null, null, "kg"))
                .then()
                .statusCode(200)
                .body("codigo", equalTo("CEM-01"))
                .body("tipo", equalTo("MATERIAL"));
    }

    @Test
    void un_codigo_repetido_o_vacio_se_rechaza_igual_que_al_crear() {
        String cemento = obra.insumo("CEM", "MATERIAL", "8.50");
        obra.insumo("ARE", "MATERIAL", "12");

        for (String malo : List.of("ARE", " ", "", "x".repeat(51))) {
            Response alCrear = obra.req().body(cambio(malo, "MATERIAL", "kg")).post(ruta);
            Response alEditar = editar(cemento, cambio(malo, "MATERIAL", "kg"));
            assertEquals(400, alEditar.statusCode(), "«" + malo + "»");
            assertEquals(alCrear.<String>path("codigo"), alEditar.path("codigo"));
            assertEquals(alCrear.<String>path("mensaje"), alEditar.path("mensaje"));
        }
        assertEquals(List.of("ARE", "CEM"), base.leer("SELECT codigo FROM insumo ORDER BY codigo"));
        // El suyo no cuenta como repetido.
        editar(cemento, cambio("CEM", "MATERIAL", "kg")).then().statusCode(200);
    }

    /** Es lo que avisa la pantalla al cambiarlo. */
    @Test
    void un_csv_con_el_codigo_anterior_crea_otro_insumo_y_con_el_nuevo_actualiza() {
        String cemento = obra.insumo("CEM", "MATERIAL", "8.50");
        editar(cemento, cambio("CEM-01", null, "kg")).then().statusCode(200);

        obra.importarInsumos("codigo,tipo,descripcion,unidad,precio\nCEM-01,MATERIAL,Insumo,kg,9.10\n")
                .then()
                .statusCode(200)
                .body("actualizados", equalTo(1))
                .body("creados", equalTo(0));
        obra.importarInsumos("codigo,tipo,descripcion,unidad,precio\nCEM,MATERIAL,Insumo,kg,8.50\n")
                .then()
                .statusCode(200)
                .body("creados", equalTo(1));

        assertEquals(
                List.of("CEM|8.500000", "CEM-01|9.100000"),
                base.leer("SELECT codigo || '|' || precio_unitario FROM insumo ORDER BY codigo"));
    }

    // ── Tipo ─────────────────────────────────────────────────────────────────────────────────────────

    @Test
    void sin_uso_el_tipo_cambia_y_la_unidad_con_el() {
        String peon = obra.insumo("PEO", "MATERIAL", "8.50");
        List<String> fecha = base.leer("SELECT updated_at::text FROM insumo");

        editar(peon, cambio(null, "MANO_OBRA", "kg"))
                .then()
                .statusCode(200)
                .body("tipo", equalTo("MANO_OBRA"))
                .body("unidad", equalTo("h"));
        editar(peon, cambio(null, "EQUIPO", null)).then().statusCode(200).body("unidad", equalTo("h"));
        editar(peon, cambio(null, "TRANSPORTE", null))
                .then()
                .statusCode(400)
                .body("codigo", equalTo("validacion"))
                .body("mensaje", equalTo("Unidad requerida"));
        editar(peon, cambio(null, "TRANSPORTE", "m3-km")).then().statusCode(200).body("unidad", equalTo("m3-km"));

        assertEquals(fecha, base.leer("SELECT updated_at::text FROM insumo"));
        // Y ya se comporta como lo que es.
        obra.fila(obra.apu("A-1"), "TRANSPORTE", peon, "2", null);
    }

    @Test
    void en_uso_el_tipo_no_cambia_y_se_dice_en_cuantos_apu() {
        String cemento = obra.insumo("CEM", "MATERIAL", "8.50");
        String apu = obra.apu("A-1");
        obra.fila(apu, "MATERIAL", cemento, "2", null);
        obra.fila(apu, "MATERIAL", cemento, "3", null);
        obra.duplicarVersion();
        List<String> antes = base.leer("SELECT to_jsonb(i)::text FROM insumo i");

        editar(cemento, cambio("CEM-01", "TRANSPORTE", "kg"))
                .then()
                .statusCode(409)
                .body("codigo", equalTo("insumo-en-uso"))
                .body("mensaje", containsString("se usa en 2 APU"))
                .body("mensaje", containsString("Crea otro insumo con el tipo correcto"));

        assertEquals(antes, base.leer("SELECT to_jsonb(i)::text FROM insumo i"));
        // Repetir el que tiene no es cambiarlo.
        editar(cemento, cambio(null, "MATERIAL", "kg")).then().statusCode(200);
    }

    // ── A la vez que otra petición lo agrega a un APU ────────────────────────────────────────────────

    @Test
    void si_se_agrega_a_un_apu_mientras_tanto_el_tipo_ya_no_cambia() throws Exception {
        String cemento = obra.insumo("CEM", "MATERIAL", "8.50");
        String apu = obra.apu("A-1");

        List<Integer> estados =
                aLaVez(() -> agregar(apu, "MATERIAL", cemento), () -> editar(cemento, cambio(null, "EQUIPO", null)));

        assertEquals(List.of(201, 409), estados);
        assertEquals(List.of("MATERIAL"), tiposFrenteASuSeccion());
    }

    @Test
    void si_el_tipo_cambia_primero_la_fila_se_rechaza() throws Exception {
        String cemento = obra.insumo("CEM", "MATERIAL", "8.50");
        String apu = obra.apu("A-1");

        List<Integer> estados =
                aLaVez(() -> editar(cemento, cambio(null, "EQUIPO", null)), () -> agregar(apu, "MATERIAL", cemento));

        assertEquals(List.of(200, 400), estados);
        assertEquals(List.of(), tiposFrenteASuSeccion());
    }

    private List<Integer> aLaVez(Callable<Response> primera, Callable<Response> segunda) throws Exception {
        try (ColaDeBloqueos cola = ColaDeBloqueos.retener(ds, "proyecto", obra.proyectoId)) {
            cola.encolar(primera);
            cola.encolar(segunda);
            return cola.soltar().stream().map(Response::statusCode).toList();
        }
    }

    /** El tipo del insumo de cada fila; falla si alguno no es el de su sección. */
    private List<String> tiposFrenteASuSeccion() {
        return base.leer("SELECT CASE WHEN i.tipo = s.tipo THEN i.tipo ELSE 'ROTA' END FROM apu_detalle d "
                + "JOIN apu_seccion s ON s.id = d.seccion_id JOIN insumo i ON i.id = d.insumo_id");
    }

    private Response agregar(String apu, String seccion, String insumo) {
        return obra.req()
                .body(Map.of("seccionTipo", seccion, "insumoId", insumo, "cantidad", 1))
                .post("/api/v1/apus/" + apu + "/detalles");
    }

    // ── Base personal ────────────────────────────────────────────────────────────────────────────────

    /** Una plantilla nombra al de la base personal por su código y su texto; con otro tipo no lo encontraría. */
    @Test
    void el_de_una_base_personal_no_cambia_de_tipo_si_una_plantilla_suya_lo_usa() {
        String personal = obra.req()
                .body(Map.of("nombre", "Mis precios"))
                .post("/api/v1/bases-personales")
                .then()
                .statusCode(201)
                .extract()
                .path("id");
        String insumos = "/api/v1/bases-personales/" + personal + "/insumos";
        String cal = crearEn(insumos, "CAL", "Cal");
        String yeso = crearEn(insumos, "YES", "Yeso");
        String apu = obra.apu("A-1");
        obra.fila(apu, "MATERIAL", cal, "1", null);
        obra.req()
                .body(Map.of("nombre", "Encalado"))
                .post("/api/v1/apus/" + apu + "/guardar-plantilla")
                .then()
                .statusCode(201);

        obra.req()
                .body(cuerpo("CAL", "TRANSPORTE", "Cal", "kg"))
                .put(insumos + "/" + cal)
                .then()
                .statusCode(409)
                .body("codigo", equalTo("insumo-en-uso"))
                .body("mensaje", containsString("se usa en 1 plantilla de APU"));
        obra.req()
                .body(cuerpo("YES-1", "TRANSPORTE", "Yeso", "kg"))
                .put(insumos + "/" + yeso)
                .then()
                .statusCode(200)
                .body("codigo", equalTo("YES-1"))
                .body("tipo", equalTo("TRANSPORTE"));
        // El mismo texto y código en la base de otra persona no es el de esa plantilla.
        ObraApi otra = ObraApi.nueva(mailbox, "otra-codigo-y-tipo@ex.com");
        String suya = otra.req()
                .body(Map.of("nombre", "Otra"))
                .post("/api/v1/bases-personales")
                .path("id");
        String suCal = otra.req()
                .body(cuerpo("CAL", "MATERIAL", "Cal", "kg"))
                .post("/api/v1/bases-personales/" + suya + "/insumos")
                .path("id");
        otra.req()
                .body(cuerpo("CAL", "TRANSPORTE", "Cal", "kg"))
                .put("/api/v1/bases-personales/" + suya + "/insumos/" + suCal)
                .then()
                .statusCode(200);
    }

    private String crearEn(String insumos, String codigo, String descripcion) {
        return obra.req()
                .body(cuerpo(codigo, "MATERIAL", descripcion, "kg"))
                .post(insumos)
                .then()
                .statusCode(201)
                .extract()
                .path("id");
    }

    private Response editar(String insumo, Map<String, Object> cambio) {
        return obra.req().body(cambio).put(ruta + "/" + insumo);
    }

    private static Map<String, Object> cambio(String codigo, String tipo, String unidad) {
        return cuerpo(codigo, tipo, "Insumo", unidad);
    }

    /** Lo nulo no se envía. */
    private static Map<String, Object> cuerpo(String codigo, String tipo, String descripcion, String unidad) {
        Map<String, Object> body = new LinkedHashMap<>();
        if (codigo != null) body.put("codigo", codigo);
        if (tipo != null) body.put("tipo", tipo);
        body.put("descripcion", descripcion);
        if (unidad != null) body.put("unidad", unidad);
        body.put("precioUnitario", "8.50");
        return body;
    }
}
