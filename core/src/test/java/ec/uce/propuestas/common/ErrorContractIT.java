package ec.uce.propuestas.common;

import static io.restassured.RestAssured.given;
import static io.restassured.http.ContentType.JSON;
import static org.hamcrest.Matchers.*;

import ec.uce.propuestas.support.AuthSupport;
import ec.uce.propuestas.usuario.auth.RecordingEnviadorCorreo;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import java.sql.Connection;
import java.sql.Statement;
import java.util.Map;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Verifica que todos los errores HTTP sigan el contract de
 * {@code ErrorPayload}: {@code {codigo, mensaje}} — nunca el formato
 * ViolationReport nativo de Quarkus ni bodies vacíos.
 */
@QuarkusTest
class ErrorContractIT {

    @Inject
    RecordingEnviadorCorreo mailbox;

    @Inject
    DataSource ds;

    @BeforeEach
    void reset() throws Exception {
        mailbox.clear();
        try (Connection con = ds.getConnection();
                Statement st = con.createStatement()) {
            st.execute("TRUNCATE TABLE token_usuario, refresh_token, usuario RESTART IDENTITY CASCADE");
        }
    }

    /** 401 sin token → body contract (no vacío) */
    @Test
    void sin_token_401_con_body_contract() {
        given().when().get("/api/v1/perfil").then().statusCode(401).body("codigo", equalTo("credenciales-invalidas"));
    }

    /** 401 con token basura → body contract */
    @Test
    void token_basura_401_con_body_contract() {
        given().header("Authorization", "Bearer garbage.token.here")
                .when()
                .get("/api/v1/perfil")
                .then()
                .statusCode(401)
                .body("codigo", equalTo("credenciales-invalidas"))
                .body("mensaje", equalTo("Token ausente, inválido o expirado"));
    }

    /** Una página tan lejana que las filas que se salta no caben en un int → 400, en todas las listas. */
    @Test
    void pagina_fuera_de_rango_400_con_body_contract() {
        String token = AuthSupport.registrarConToken(mailbox, "paginas@ex.com");
        for (String consulta : new String[] {
            "plantillas-apu/busqueda?page=16777216&size=200",
            "plantillas-apu/busqueda?page=2147483647",
            "proyectos?page=16777216&size=200",
            "proyectos?page=200000&size=200000"
        }) {
            given().header("Authorization", "Bearer " + token)
                    .get("/api/v1/" + consulta)
                    .then()
                    .statusCode(400)
                    .body("codigo", equalTo("validacion"))
                    .body("mensaje", equalTo("page es demasiado grande"));
        }
        given().header("Authorization", "Bearer " + token)
                .get("/api/v1/plantillas-apu/busqueda?page=10737418&size=200")
                .then()
                .statusCode(200)
                .body("items.size()", equalTo(0));
    }

    /** Aunque el proyecto, el presupuesto o la base no existan: la página se mira antes. */
    @Test
    void pagina_que_no_se_puede_pedir_400_en_todas_las_listas() {
        String token = AuthSupport.registrarConToken(mailbox, "negativas@ex.com");
        String id = "0192f6c4-7c8a-7000-8000-000000000999";
        for (String lista : new String[] {
            "proyectos",
            "plantillas-apu/busqueda",
            "presupuestos/" + id + "/apus",
            "proyectos/" + id + "/insumos",
            "proyectos/" + id + "/insumos/selector",
            "bases-centrales/" + id + "/insumos",
            "bases-personales/" + id + "/insumos"
        }) {
            Map.of(
                            "page=-1", "El parámetro page no puede ser negativo",
                            "size=0", "El parámetro size debe ser mayor que 0",
                            "size=-1", "El parámetro size debe ser mayor que 0",
                            "page=2147483648", "El parámetro page debe ser un número entero, como máximo 2147483647",
                            "size=99999999999999999999",
                                    "El parámetro size debe ser un número entero, como máximo 2147483647")
                    .forEach((consulta, mensaje) -> given().header("Authorization", "Bearer " + token)
                            .get("/api/v1/" + lista + "?" + consulta)
                            .then()
                            .statusCode(400)
                            .body("codigo", equalTo("validacion"))
                            .body("mensaje", equalTo(mensaje)));
        }
    }

    /** Validación @Valid en body → 400 contract (no ViolationReport nativo) */
    @Test
    void validacion_400_con_body_contract() {
        given().contentType(JSON)
                .body("{}")
                .when()
                .post("/api/v1/auth/registro")
                .then()
                .statusCode(400)
                .body("codigo", equalTo("validacion"))
                .body("mensaje", not(emptyString()));
    }

    /** Path param malformado/no-v7 → 400 validacion antes de consultar persistencia. */
    @Test
    void path_param_invalido_400_validacion() {
        String token = AuthSupport.registrarConToken(mailbox, "con@ex.com");
        given().header("Authorization", "Bearer " + token)
                .when()
                .get("/api/v1/proyectos/empty/insumos")
                .then()
                .statusCode(400)
                .body("codigo", equalTo("validacion"))
                .body("mensaje", equalTo("Identificador público inválido: se requiere UUIDv7"));
    }

    /** Bean Validation responde en español aunque el navegador o la JVM estén en otro idioma. */
    @Test
    void los_mensajes_de_validacion_salen_en_espanol() {
        for (String idioma : new String[] {"en-US,en;q=0.9", "es-EC"}) {
            given().contentType("application/json")
                    .header("Accept-Language", idioma)
                    .body("{\"email\":\"a@ex.com\",\"password\":\"\"}")
                    .post("/api/v1/auth/login")
                    .then()
                    .statusCode(400)
                    .body("codigo", equalTo("validacion"))
                    .body("mensaje", equalTo("no debe estar vacío"));
        }
    }

    /** Sin cuerpo en un recurso con DTO obligatorio → 400 validacion, no 500 (público y con sesión). */
    @Test
    void sin_cuerpo_400_validacion() {
        for (String ruta : new String[] {"/api/v1/auth/login", "/api/v1/auth/registro", "/api/v1/auth/logout"}) {
            given().contentType(JSON)
                    .when()
                    .post(ruta)
                    .then()
                    .statusCode(400)
                    .body("codigo", equalTo("validacion"))
                    .body("mensaje", equalTo("El cuerpo de la petición debe ser un objeto JSON"));
        }
        String token = AuthSupport.registrarConToken(mailbox, "sincuerpo@ex.com");
        given().header("Authorization", "Bearer " + token)
                .contentType(JSON)
                .when()
                .post("/api/v1/proyectos")
                .then()
                .statusCode(400)
                .body("codigo", equalTo("validacion"));
        given().header("Authorization", "Bearer " + token)
                .contentType(JSON)
                .when()
                .put("/api/v1/perfil")
                .then()
                .statusCode(400)
                .body("codigo", equalTo("validacion"));
    }
}
