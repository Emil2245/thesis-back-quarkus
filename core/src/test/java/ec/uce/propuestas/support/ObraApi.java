package ec.uce.propuestas.support;

import static io.restassured.RestAssured.given;
import static io.restassured.http.ContentType.JSON;

import ec.uce.propuestas.usuario.auth.RecordingEnviadorCorreo;
import io.restassured.path.json.JsonPath;
import io.restassured.response.Response;
import io.restassured.specification.RequestSpecification;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Arma por la API una obra mínima (proyecto, insumos, APU, capítulo, rubros) para pruebas de integración. */
public final class ObraApi {

    public final String token;
    public final String proyectoId;
    public final String presupuestoId;

    private ObraApi(String token, String proyectoId, String presupuestoId) {
        this.token = token;
        this.proyectoId = proyectoId;
        this.presupuestoId = presupuestoId;
    }

    /** Registra un usuario nuevo y crea su proyecto con %HM 5 % y %CI 0 %. */
    public static ObraApi nueva(RecordingEnviadorCorreo mailbox, String email) {
        String token = AuthSupport.registrarConToken(mailbox, email);
        return conToken(token);
    }

    public static ObraApi conToken(String token) {
        String proyectoId = req(token)
                .body(Map.of(
                        "nombreProyecto", "Obra de prueba",
                        "anio", 2026,
                        "plazoEjecucion", 6,
                        "plazoUnidad", "MES",
                        "direccionInstitucional", "UCE"))
                .post("/api/v1/proyectos")
                .then()
                .statusCode(201)
                .extract()
                .path("id");
        req(token)
                .body(Map.of(
                        "porcentajeIndirecto", "0.0000",
                        "ciIndividualHabilitado", false,
                        "politicaOverrides", "PRESERVAR"))
                .put("/api/v1/proyectos/" + proyectoId + "/ci")
                .then()
                .statusCode(200);
        String presupuestoId = req(token)
                .get("/api/v1/proyectos/" + proyectoId + "/presupuestos")
                .then()
                .statusCode(200)
                .extract()
                .path("[0].presupuestoId");
        return new ObraApi(token, proyectoId, presupuestoId);
    }

    public static RequestSpecification req(String token) {
        return given().contentType(JSON).header("Authorization", "Bearer " + token);
    }

    public RequestSpecification req() {
        return req(token);
    }

    public Response cambiarHerramientaMenor(String porcentaje) {
        return req().body(Map.of(
                        "porcentajeHerramientaMenor", porcentaje,
                        "porcentajeIndirecto", "0.0000",
                        "iva", "0.1500",
                        "moneda", "USD"))
                .put("/api/v1/proyectos/" + proyectoId + "/parametros");
    }

    public String insumo(String codigo, String tipo, String precio) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("codigo", codigo);
        body.put("tipo", tipo);
        body.put("descripcion", "Insumo " + codigo);
        body.put("unidad", tipo.equals("MATERIAL") ? "kg" : "h");
        body.put("precioUnitario", precio);
        return req().body(body)
                .post("/api/v1/proyectos/" + proyectoId + "/insumos")
                .then()
                .statusCode(201)
                .extract()
                .path("id");
    }

    public Response cambiarPrecio(String insumoId, String precio) {
        return req().body(Map.of("descripcion", "Insumo editado", "unidad", "h", "precioUnitario", precio))
                .put("/api/v1/proyectos/" + proyectoId + "/insumos/" + insumoId);
    }

    public Response importarInsumos(String csv) {
        return given().header("Authorization", "Bearer " + token)
                .multiPart("archivo", "insumos.csv", csv.getBytes(java.nio.charset.StandardCharsets.UTF_8), "text/csv")
                .post("/api/v1/proyectos/" + proyectoId + "/insumos/importar");
    }

    public String apu(String codigo) {
        return req().body(Map.of("codigo", codigo, "descripcion", "APU " + codigo, "unidad", "u"))
                .post("/api/v1/presupuestos/" + presupuestoId + "/apus")
                .then()
                .statusCode(201)
                .extract()
                .path("id");
    }

    public void fila(String apuId, String seccion, String insumoId, String cantidad, String rendimiento) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("seccionTipo", seccion);
        body.put("insumoId", insumoId);
        body.put("cantidad", cantidad);
        if (rendimiento != null) body.put("rendimiento", rendimiento);
        req().body(body).post("/api/v1/apus/" + apuId + "/detalles").then().statusCode(201);
    }

    /** Crea un capítulo raíz y devuelve su identificador. */
    public String capitulo(String descripcion) {
        List<String> ids = req().body(Map.of("descripcion", descripcion))
                .post("/api/v1/presupuestos/" + presupuestoId + "/capitulos")
                .then()
                .statusCode(201)
                .extract()
                .path("capitulos.id");
        return ids.get(ids.size() - 1);
    }

    public void rubro(String capituloId, String apuId, String cantidad) {
        req().body(Map.of("apuId", apuId, "cantidad", cantidad))
                .post("/api/v1/presupuestos/" + presupuestoId + "/capitulos/" + capituloId + "/rubros")
                .then()
                .statusCode(201);
    }

    public Response cambiarCantidad(String capituloId, String rubroId, String cantidad) {
        return req().body(Map.of("cantidad", cantidad))
                .patch("/api/v1/presupuestos/" + presupuestoId + "/capitulos/" + capituloId + "/rubros/" + rubroId);
    }

    /** Duplica la versión vigente y devuelve el identificador de la copia. */
    public String duplicarVersion() {
        return req().body(Map.of("origenId", presupuestoId))
                .post("/api/v1/proyectos/" + proyectoId + "/presupuestos")
                .then()
                .statusCode(201)
                .extract()
                .path("presupuestoId");
    }

    public String cronograma(int periodos) {
        return req().body(Map.of("unidadTiempo", "MES", "numeroPeriodos", periodos))
                .post("/api/v1/presupuestos/" + presupuestoId + "/cronograma")
                .then()
                .statusCode(201)
                .extract()
                .path("id");
    }

    public JsonPath arbol(String presupuesto) {
        return leer("/api/v1/presupuestos/" + presupuesto);
    }

    public JsonPath leer(String ruta) {
        return req().get(ruta).then().statusCode(200).extract().jsonPath();
    }
}
