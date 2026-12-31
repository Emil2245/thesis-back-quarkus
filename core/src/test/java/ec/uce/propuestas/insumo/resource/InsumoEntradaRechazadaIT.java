package ec.uce.propuestas.insumo.resource;

import static io.restassured.RestAssured.given;
import static java.nio.charset.StandardCharsets.UTF_8;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.not;

import ec.uce.propuestas.support.ObraApi;
import ec.uce.propuestas.usuario.auth.RecordingEnviadorCorreo;
import io.quarkus.test.junit.QuarkusTest;
import io.restassured.response.ValidatableResponse;
import jakarta.inject.Inject;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** H-5.1 y H-5.2 — lo que la base no admite se informa bien, y ningún código legítimo da 500. */
@QuarkusTest
class InsumoEntradaRechazadaIT {

    private static final String CABECERA = "codigo,tipo,descripcion,unidad,precio\n";

    @Inject
    RecordingEnviadorCorreo mailbox;

    @ParameterizedTest
    @ValueSource(strings = {"0.0000001", "0.0000004999", "99999999.9999999"})
    void un_precio_que_no_cabe_se_informa_y_las_demas_filas_se_guardan(String precio) {
        ObraApi obra = ObraApi.nueva(mailbox, "h51-" + precio.replace(".", "") + "@ex.com");

        importar(
                        obra,
                        CABECERA + "M-1,MATERIAL,Uno,kg,1.50\nM-2,MATERIAL,Dos,kg," + precio
                                + "\nM-3,MATERIAL,Tres,kg,0.0000005\n")
                .statusCode(200)
                .body("creados", equalTo(2))
                .body("errores.fila", contains(3))
                .body("errores.campo", contains("precio"))
                .body("errores[0].mensaje", not(containsString("insert")));

        insumos(obra).body("items.codigo", containsInAnyOrder("M-1", "M-3"));
    }

    /** El carácter nulo pasa el parser y PostgreSQL lo rechaza: la transacción ya no puede guardar nada. */
    @Test
    void si_la_base_rechaza_una_fila_no_se_informa_exito_ni_se_muestra_el_sql() {
        ObraApi obra = ObraApi.nueva(mailbox, "h51-nulo@ex.com");

        importar(obra, CABECERA + "M-1,MATERIAL,Uno,kg,1.50\nM-2,MATERIAL,D\u0000s,kg,2\n")
                .statusCode(400)
                .body("codigo", equalTo("validacion"))
                .body("mensaje", containsString("fila 3"))
                .body("mensaje", containsString("No se importó ninguna fila"))
                .body("mensaje", not(containsString("insert")));

        insumos(obra).body("items", empty());
    }

    @ParameterizedTest
    @ValueSource(strings = {"VAR12@20", "TOKEN-1", "HASH1", "EMAIL-1"})
    void un_codigo_con_palabras_reservadas_de_la_bitacora_se_puede_crear(String codigo) {
        ObraApi obra = ObraApi.nueva(mailbox, "h52-" + codigo.hashCode() + "@ex.com");
        obra.req()
                .body(Map.of(
                        "codigo", codigo,
                        "tipo", "MATERIAL",
                        "descripcion", "Varilla",
                        "unidad", "kg",
                        "precioUnitario", "1.50"))
                .post("/api/v1/proyectos/" + obra.proyectoId + "/insumos")
                .then()
                .statusCode(201)
                .body("codigo", equalTo(codigo));
    }

    /** H-26: la importación ya la exigía. */
    @ParameterizedTest
    @ValueSource(strings = {"MATERIAL", "TRANSPORTE"})
    void sin_unidad_no_se_crea_ni_se_edita(String tipo) {
        ObraApi obra = ObraApi.nueva(mailbox, "h26-" + tipo.toLowerCase() + "@ex.com");
        String ruta = "/api/v1/proyectos/" + obra.proyectoId + "/insumos";
        String id = obra.insumo("U-1", tipo, "1.50");
        for (String unidad : new String[] {null, "", "  "}) {
            Map<String, Object> cuerpo = new HashMap<>(Map.of("descripcion", "Sin unidad", "precioUnitario", "1.50"));
            cuerpo.put("unidad", unidad);
            sinUnidad(obra.req().body(cuerpo).put(ruta + "/" + id).then());
            cuerpo.put("codigo", "U-2");
            cuerpo.put("tipo", tipo);
            sinUnidad(obra.req().body(cuerpo).post(ruta).then());
        }
        insumos(obra).body("items.descripcion", contains("Insumo U-1"));
    }

    /** La de mano de obra y equipo es siempre la hora: no hace falta enviarla. */
    @Test
    void mano_de_obra_y_equipo_no_necesitan_unidad() {
        ObraApi obra = ObraApi.nueva(mailbox, "h26-hora@ex.com");
        for (String tipo : new String[] {"MANO_OBRA", "EQUIPO"}) {
            obra.req()
                    .body(Map.of("codigo", tipo, "tipo", tipo, "descripcion", tipo, "precioUnitario", "1.50"))
                    .post("/api/v1/proyectos/" + obra.proyectoId + "/insumos")
                    .then()
                    .statusCode(201)
                    .body("unidad", equalTo("h"));
        }
    }

    private static void sinUnidad(ValidatableResponse respuesta) {
        respuesta.statusCode(400).body("codigo", equalTo("validacion")).body("mensaje", equalTo("Unidad requerida"));
    }

    private static ValidatableResponse importar(ObraApi obra, String csv) {
        return given().header("Authorization", "Bearer " + obra.token)
                .multiPart("archivo", "insumos.csv", csv.getBytes(UTF_8), "text/csv")
                .post("/api/v1/proyectos/" + obra.proyectoId + "/insumos/importar")
                .then();
    }

    private static ValidatableResponse insumos(ObraApi obra) {
        return obra.req()
                .get("/api/v1/proyectos/" + obra.proyectoId + "/insumos")
                .then()
                .statusCode(200);
    }
}
