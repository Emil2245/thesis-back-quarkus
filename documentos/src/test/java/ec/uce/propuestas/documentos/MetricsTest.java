package ec.uce.propuestas.documentos;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

import ec.uce.propuestas.documentos.storage.S3PrivateObjectStore;
import io.quarkus.test.InjectMock;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.TestProfile;
import io.restassured.response.ValidatableResponse;
import org.junit.jupiter.api.Test;

@QuarkusTest
@TestProfile(ServiceJwtTestProfile.class)
class MetricsTest {
    private static final String PATH = "/internal/v1/export";
    private static final String OPERATION_ID = "01900000-0000-7000-8000-000000000001";
    private static final String UPLOAD = """
            {"schemaVersion":1,"key":"exports/%1$s","operationId":"%1$s","fingerprint":"%2$s",
             "filename":"metricas-privado.docx","specification":
             {"schemaVersion":1,"presupuestoId":"%1$s","nombreProyecto":"ProyectoPrivado","anio":2026,
              "titulo1":"T","titulo2":"S","fechaExportacion":"2026-11-07","especificaciones":[
              {"codigo":"A-1","descripcion":"Losa","unidad":"u","especificacionTecnica":"Texto"}]}}
            """.formatted(OPERATION_ID, "a".repeat(64));
    private static final String UNKNOWN_TYPE = """
            {"schemaVersion":1,"key":"exports/%1$s","operationId":"%1$s","fingerprint":"%2$s",
             "filename":"x.pdf","projection":{"schemaVersion":1,"documento":"tipo-inventado","formato":"pdf",
              "opciones":{},"snapshot":{"presupuestoId":"%1$s","version":1,"vigente":true,"total":0,
              "firmantes":[],"capitulos":[],"apus":[]}}}
            """.formatted(OPERATION_ID, "a".repeat(64));

    @InjectMock
    S3PrivateObjectStore storage;

    @Test
    void publishesGenerationTimerAndHttpHistogramWithoutCredentials() {
        when(storage.store(anyString(), any(byte[].class), anyString(), anyString(), anyString()))
                .thenAnswer(call -> new S3PrivateObjectStore.StoredObject(
                        call.getArgument(0), 1, "checksum", call.getArgument(2), call.getArgument(3)));

        upload(UPLOAD).statusCode(200);

        metrics()
                .body(containsString("documentos_generacion_seconds_count"
                        + "{documento=\"especificaciones\",formato=\"docx\",resultado=\"ok\"}"))
                .body(containsString("http_server_requests_seconds_bucket"))
                .body(not(containsString(OPERATION_ID)))
                .body(not(containsString("metricas-privado")))
                .body(not(containsString("ProyectoPrivado")));
    }

    @Test
    void failedGenerationNeverCopiesRequestTextIntoLabels() {
        upload(UNKNOWN_TYPE).statusCode(400);

        metrics()
                .body(containsString("documentos_generacion_seconds_count"
                        + "{documento=\"desconocido\",formato=\"pdf\",resultado=\"error\"}"))
                .body(not(containsString("tipo-inventado")));
    }

    @Test
    void businessRoutesStillRequireServiceJwt() {
        for (String path : new String[] {PATH, PATH + "/reconcile"}) {
            given().contentType("application/json")
                    .body(UPLOAD)
                    .when()
                    .post(path)
                    .then()
                    .statusCode(401);
        }
    }

    private static ValidatableResponse upload(String body) {
        return given().auth()
                .oauth2(ServiceJwtTestProfile.exportToken(OPERATION_ID))
                .contentType("application/json")
                .body(body)
                .when()
                .post(PATH)
                .then();
    }

    private static ValidatableResponse metrics() {
        return given().when().get("/q/metrics").then().statusCode(200);
    }
}
