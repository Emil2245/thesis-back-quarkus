package ec.uce.propuestas.presupuesto.resource;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;

import ec.uce.propuestas.support.ObraApi;
import ec.uce.propuestas.usuario.auth.RecordingEnviadorCorreo;
import io.quarkus.test.junit.QuarkusTest;
import io.restassured.path.json.JsonPath;
import jakarta.inject.Inject;
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** H-4.2 — una fila sin insumo y con precio 0 bloquea la exportación y se dice en qué rubro está. */
@QuarkusTest
class FilasPendientesExportacionIT {

    private static final String CODIGO = "presupuesto-filas-pendientes";

    @Inject
    RecordingEnviadorCorreo mailbox;

    @Test
    void fila_pendiente_de_plantilla_bloquea_la_exportacion_hasta_ponerle_precio() {
        // Plantilla con mano de obra y un material que el segundo proyecto no tiene.
        ObraApi origen = ObraApi.nueva(mailbox, "h42-pendientes@ex.com");
        String apuOrigen = origen.apu("ORIGEN");
        origen.fila(apuOrigen, "MANO_OBRA", origen.insumo("MO-1", "MANO_OBRA", "10"), "1", "1");
        origen.fila(apuOrigen, "MATERIAL", origen.insumo("ZZMAT", "MATERIAL", "50"), "2", null);
        String plantilla = origen.req()
                .body(Map.of("nombre", "Con material"))
                .post("/api/v1/apus/" + apuOrigen + "/guardar-plantilla")
                .then()
                .statusCode(201)
                .extract()
                .path("id");

        ObraApi obra = ObraApi.conToken(origen.token);
        String mo = obra.insumo("MO-1", "MANO_OBRA", "10");
        String completo = obra.apu("OK");
        obra.fila(completo, "MANO_OBRA", mo, "1", "1");
        Map<String, Object> nuevo = new LinkedHashMap<>();
        nuevo.put("codigo", "PEND");
        nuevo.put("descripcion", "APU con fila pendiente");
        nuevo.put("unidad", "u");
        nuevo.put("plantillaId", plantilla);
        String pendiente = obra.req()
                .body(nuevo)
                .post("/api/v1/presupuestos/" + obra.presupuestoId + "/apus")
                .then()
                .extract()
                .path("id");
        String capitulo = obra.capitulo("Obra");
        obra.rubro(capitulo, completo, "1");
        obra.rubro(capitulo, pendiente, "1");
        obra.cronograma(3);

        String validacion = "/api/v1/presupuestos/" + obra.presupuestoId + "/validacion";
        obra.req()
                .get(validacion)
                .then()
                .statusCode(200)
                .body("exportable", equalTo(false))
                .body("itemsPuCero", empty())
                .body("itemsSinActividad", empty())
                .body("itemsConFilasPendientes.item", contains("1.2"))
                .body("itemsConFilasPendientes.codigo", contains("PEND"));

        for (String documento : new String[] {"presupuesto", "apus"}) {
            obra.req()
                    .get("/api/v1/documentos/" + documento + "/" + obra.presupuestoId + "/preflight?formato=xlsx")
                    .then()
                    .statusCode(200)
                    .body("exportable", equalTo(false))
                    .body("bloqueos.codigo", contains(CODIGO))
                    .body("bloqueos[0].rubros.item", contains("1.2"));
            obra.req()
                    .header("Idempotency-Key", "01920000-0000-7000-8000-000000000042")
                    .body(Map.of("formato", "xlsx"))
                    .post("/api/v1/documentos/" + documento + "/" + obra.presupuestoId + "/exportaciones")
                    .then()
                    .statusCode(409)
                    .body("bloqueos.codigo", contains(CODIGO));
        }
        String cronograma = "/api/v1/documentos/cronograma/" + obra.presupuestoId + "/preflight?formato=xlsx";
        obra.req()
                .get(cronograma)
                .then()
                .statusCode(200)
                .body("exportable", equalTo(false))
                .body("bloqueos.codigo", contains(CODIGO))
                .body("bloqueos[0].detalle", containsString("1.2"));

        // Con un precio escrito a mano la fila deja de estar pendiente.
        JsonPath apu = obra.leer("/api/v1/apus/" + pendiente);
        String fila = apu.getString("secciones.find { it.tipo == 'MATERIAL' }.detalles[0].id");
        obra.req()
                .body(Map.of("precioOverride", "50"))
                .patch("/api/v1/apus/" + pendiente + "/detalles/" + fila)
                .then()
                .statusCode(200);

        obra.req()
                .get(validacion)
                .then()
                .statusCode(200)
                .body("exportable", equalTo(true))
                .body("itemsConFilasPendientes", empty());
        obra.req().get(cronograma).then().statusCode(200).body("bloqueos.codigo", not(hasItem(CODIGO)));
    }
}
