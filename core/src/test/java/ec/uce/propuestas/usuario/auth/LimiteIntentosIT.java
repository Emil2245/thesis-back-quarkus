package ec.uce.propuestas.usuario.auth;

import static io.restassured.RestAssured.given;
import static io.restassured.http.ContentType.JSON;
import static org.hamcrest.Matchers.*;

import ec.uce.propuestas.usuario.auth.dto.*;
import io.quarkus.test.junit.QuarkusTest;
import io.restassured.response.ValidatableResponse;
import jakarta.inject.Inject;
import java.sql.Connection;
import java.sql.Statement;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Plan 045 — límite de intentos de inicio de sesión (5 fallos en 15 min bloquean 15 min). */
@QuarkusTest
class LimiteIntentosIT {

    private static final String CLAVE = "Pass1234";
    private static final String MALA = "Mala12345";

    @Inject
    RecordingEnviadorCorreo mailbox;

    @Inject
    DataSource ds;

    @BeforeEach
    void reset() throws Exception {
        mailbox.clear();
        sql("TRUNCATE TABLE intento_inicio_sesion, token_usuario, refresh_token, usuario RESTART IDENTITY CASCADE");
    }

    @Test
    void cinco_fallos_bloquean_incluso_con_la_clave_correcta() {
        registrarYVerificar("lia@ex.com");
        for (int i = 0; i < 5; i++)
            login("lia@ex.com", MALA).statusCode(401).body("codigo", equalTo("credenciales-invalidas"));

        login("lia@ex.com", CLAVE)
                .statusCode(429)
                .header("Retry-After", notNullValue())
                .body("codigo", equalTo("demasiados-intentos"))
                .body("mensaje", containsString("Demasiados intentos fallidos"));
    }

    /** H-16 — un correo más largo de lo que admite el estándar es un 400 en todas las rutas públicas, no un 500. */
    @Test
    void un_correo_de_mas_de_254_caracteres_es_un_400() {
        String dominio = ("b".repeat(50) + ".").repeat(4) + "com";
        String justo = "a".repeat(254 - 1 - dominio.length()) + "@" + dominio;
        login(justo, MALA).statusCode(401);

        String largo = "a" + justo;
        login(largo, MALA).statusCode(400).body("codigo", equalTo("validacion"));
        for (var ruta : java.util.Map.of(
                        "recuperar", new RecuperarPasswordRequest(largo),
                        "reenviar-verificacion", new ReenviarVerificacionRequest(largo),
                        "registro", new RegistroRequest("Largo", largo, CLAVE, CLAVE, true))
                .entrySet()) {
            given().contentType(JSON)
                    .body(ruta.getValue())
                    .post("/api/v1/auth/" + ruta.getKey())
                    .then()
                    .statusCode(400)
                    .body("codigo", equalTo("validacion"));
        }
    }

    @Test
    void cuatro_fallos_no_bloquean() {
        registrarYVerificar("max@ex.com");
        for (int i = 0; i < 4; i++) login("max@ex.com", MALA).statusCode(401);
        login("max@ex.com", CLAVE).statusCode(200);
    }

    @Test
    void correo_inexistente_se_bloquea_igual_sin_revelar_la_cuenta() {
        for (int i = 0; i < 5; i++) login("fantasma@ex.com", MALA).statusCode(401);
        login("fantasma@ex.com", MALA).statusCode(429).body("codigo", equalTo("demasiados-intentos"));
    }

    @Test
    void login_correcto_reinicia_la_cuenta() {
        registrarYVerificar("noa@ex.com");
        for (int i = 0; i < 4; i++) login("noa@ex.com", MALA).statusCode(401);
        login("noa@ex.com", CLAVE).statusCode(200);
        for (int i = 0; i < 4; i++) login("noa@ex.com", MALA).statusCode(401);
        login("noa@ex.com", CLAVE).statusCode(200);
    }

    @Test
    void mayusculas_cuentan_como_el_mismo_correo() {
        registrarYVerificar("eva@ex.com");
        for (int i = 0; i < 5; i++)
            login(i % 2 == 0 ? "EVA@ex.com" : "eva@EX.com", MALA).statusCode(401);
        login("eva@ex.com", CLAVE).statusCode(429);
    }

    @Test
    void al_vencer_el_bloqueo_vuelve_a_aceptar() throws Exception {
        registrarYVerificar("teo@ex.com");
        for (int i = 0; i < 5; i++) login("teo@ex.com", MALA).statusCode(401);
        login("teo@ex.com", CLAVE).statusCode(429);

        sql("UPDATE intento_inicio_sesion SET bloqueado_hasta = now() - interval '1 second'");
        login("teo@ex.com", CLAVE).statusCode(200);
    }

    @Test
    void fallos_fuera_de_la_ventana_empiezan_de_cero() throws Exception {
        registrarYVerificar("ian@ex.com");
        for (int i = 0; i < 4; i++) login("ian@ex.com", MALA).statusCode(401);
        sql("UPDATE intento_inicio_sesion SET ventana_inicio = now() - interval '16 minutes'");
        for (int i = 0; i < 4; i++) login("ian@ex.com", MALA).statusCode(401);
        login("ian@ex.com", CLAVE).statusCode(200);
    }

    private ValidatableResponse login(String email, String clave) {
        return given().contentType(JSON)
                .body(new LoginRequest(email, clave, false))
                .post("/api/v1/auth/login")
                .then();
    }

    private void registrarYVerificar(String email) {
        given().contentType(JSON)
                .body(new RegistroRequest("Prueba", email, CLAVE, CLAVE, true))
                .post("/api/v1/auth/registro")
                .then()
                .statusCode(201);
        var token = mailbox.entregas().stream()
                .filter(e -> e.tipo().equals("verificacion") && e.destinatario().equals(email))
                .findFirst()
                .orElseThrow()
                .tokenRaw();
        given().contentType(JSON)
                .body(new VerificarEmailRequest(token))
                .post("/api/v1/auth/verificar-email")
                .then()
                .statusCode(204);
    }

    private void sql(String sentencia) throws Exception {
        try (Connection con = ds.getConnection();
                Statement st = con.createStatement()) {
            st.execute(sentencia);
        }
    }
}
