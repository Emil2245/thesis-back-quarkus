package ec.uce.propuestas.usuario.auth;

import static io.restassured.RestAssured.given;
import static io.restassured.http.ContentType.JSON;
import static org.hamcrest.Matchers.equalTo;
import static org.junit.jupiter.api.Assertions.assertEquals;

import ec.uce.propuestas.usuario.auth.dto.LoginRequest;
import ec.uce.propuestas.usuario.auth.dto.RegistroRequest;
import ec.uce.propuestas.usuario.auth.dto.VerificarEmailRequest;
import io.quarkus.test.junit.QuarkusTest;
import io.restassured.response.ValidatableResponse;
import jakarta.inject.Inject;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.util.Map;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** H-6.5 — el correo no distingue mayúsculas al registrarse, entrar ni recuperar la contraseña. */
@QuarkusTest
class CorreoSinMayusculasIT {

    @Inject
    RecordingEnviadorCorreo mailbox;

    @Inject
    DataSource ds;

    @BeforeEach
    void limpiar() {
        mailbox.clear();
    }

    @Test
    void se_guarda_en_minusculas_y_se_entra_con_cualquier_forma() {
        registrarYVerificar("Juan.H65@Ex.com", "juan.h65@ex.com");

        entrar("juan.h65@ex.com", "Pass1234").statusCode(200);
        entrar("JUAN.H65@ex.com", "Pass1234").statusCode(200);
    }

    @Test
    void no_admite_dos_cuentas_que_solo_difieren_en_mayusculas() {
        registrar("doble.h65@ex.com").statusCode(201);

        registrar("Doble.H65@ex.com").statusCode(400).body("codigo", equalTo("validacion"));
    }

    @Test
    void una_cuenta_antigua_con_mayusculas_puede_entrar_y_recuperar() throws Exception {
        registrarYVerificar("vieja.h65@ex.com", "vieja.h65@ex.com");
        cambiarCorreoGuardado("vieja.h65@ex.com", "Vieja.H65@ex.com");
        mailbox.clear();

        String token =
                entrar("vieja.h65@ex.com", "Pass1234").statusCode(200).extract().path("accessToken");
        given().header("Authorization", "Bearer " + token)
                .get("/api/v1/perfil")
                .then()
                .statusCode(200)
                .body("email", equalTo("Vieja.H65@ex.com"));

        given().contentType(JSON)
                .body(Map.of("email", "vieja.h65@ex.com"))
                .post("/api/v1/auth/recuperar")
                .then()
                .statusCode(202);
        assertEquals(
                1,
                mailbox.entregas().stream()
                        .filter(e -> e.tipo().equals("reset"))
                        .count());
    }

    @Test
    void dos_cuentas_antiguas_que_solo_difieren_en_mayusculas_no_se_mezclan() throws Exception {
        registrarYVerificar("par.h65@ex.com", "par.h65@ex.com");
        cambiarCorreoGuardado("par.h65@ex.com", "Par.H65@ex.com");
        try (Connection con = ds.getConnection();
                PreparedStatement ps = con.prepareStatement(
                        "INSERT INTO usuario (nombre, email, password_hash, email_verificado, activo) "
                                + "SELECT 'Otra', 'par.h65@ex.com', password_hash, TRUE, TRUE FROM usuario "
                                + "WHERE email = 'Par.H65@ex.com'")) {
            ps.executeUpdate();
        }

        entrar("par.h65@ex.com", "Pass1234").statusCode(200).body("usuario.email", equalTo("par.h65@ex.com"));
        entrar("Par.H65@ex.com", "Pass1234").statusCode(200).body("usuario.email", equalTo("Par.H65@ex.com"));
    }

    private static ValidatableResponse registrar(String email) {
        return given().contentType(JSON)
                .body(new RegistroRequest("Prueba", email, "Pass1234", "Pass1234", true))
                .post("/api/v1/auth/registro")
                .then();
    }

    private void registrarYVerificar(String email, String guardado) {
        registrar(email).statusCode(201).body("email", equalTo(guardado));
        String token = mailbox.entregas().stream()
                .filter(e -> e.tipo().equals("verificacion"))
                .reduce((a, b) -> b)
                .orElseThrow()
                .tokenRaw();
        given().contentType(JSON)
                .body(new VerificarEmailRequest(token))
                .post("/api/v1/auth/verificar-email")
                .then()
                .statusCode(204);
    }

    private static ValidatableResponse entrar(String email, String password) {
        return given().contentType(JSON)
                .body(new LoginRequest(email, password, false))
                .post("/api/v1/auth/login")
                .then();
    }

    private void cambiarCorreoGuardado(String de, String a) throws Exception {
        try (Connection con = ds.getConnection();
                PreparedStatement ps = con.prepareStatement("UPDATE usuario SET email = ? WHERE email = ?")) {
            ps.setString(1, a);
            ps.setString(2, de);
            assertEquals(1, ps.executeUpdate());
        }
    }
}
