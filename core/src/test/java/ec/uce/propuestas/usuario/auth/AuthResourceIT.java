package ec.uce.propuestas.usuario.auth;

import static io.restassured.RestAssured.given;
import static io.restassured.http.ContentType.JSON;
import static org.hamcrest.Matchers.*;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import ec.uce.propuestas.usuario.auth.dto.*;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import java.sql.Connection;
import java.sql.Statement;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

@QuarkusTest
class AuthResourceIT {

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

    // =========================================================================
    // TC-P01: Registration and email verification
    // =========================================================================

    /** TC-P01-01: Registro completo + verificación exitosa */
    @Test
    void TC_P01_01_registro_y_verificacion_completo() {
        // Register
        given().contentType(JSON)
                .body(new RegistroRequest("Ana", "ana@ex.com", "Pass1234", "Pass1234", true))
                .when()
                .post("/api/v1/auth/registro")
                .then()
                .statusCode(201)
                .body("emailVerificado", is(false))
                .body("email", equalTo("ana@ex.com"));

        // Extract verification token from mailbox
        var token = mailbox.entregas().stream()
                .filter(e -> e.tipo().equals("verificacion"))
                .findFirst()
                .orElseThrow()
                .tokenRaw();

        // Verify email
        given().contentType(JSON)
                .body(new VerificarEmailRequest(token))
                .when()
                .post("/api/v1/auth/verificar-email")
                .then()
                .statusCode(204);
    }

    /** Plan 024: sin aceptaPolitica el registro devuelve 400. */
    @Test
    void registro_sin_aceptar_politica_400() {
        given().contentType(JSON)
                .body(new RegistroRequest("Sin", "sin@ex.com", "Pass1234", "Pass1234", false))
                .when()
                .post("/api/v1/auth/registro")
                .then()
                .statusCode(400)
                .body("codigo", equalTo("validacion"));
    }

    /** Plan 024: con aceptaPolitica se guarda fecha y versión. */
    @Test
    void registro_con_politica_guarda_consentimiento() throws Exception {
        given().contentType(JSON)
                .body(new RegistroRequest("Con", "con@ex.com", "Pass1234", "Pass1234", true))
                .when()
                .post("/api/v1/auth/registro")
                .then()
                .statusCode(201);
        try (Connection con = ds.getConnection();
                Statement st = con.createStatement();
                var rs = st.executeQuery(
                        "SELECT politica_aceptada_en, politica_version FROM usuario WHERE email='con@ex.com'")) {
            assertTrue(rs.next());
            assertNotNull(rs.getTimestamp(1));
            assertEquals("2026-10", rs.getString(2));
        }
    }

    /** TC-P01-02: Email duplicado devuelve 400 */
    @Test
    void TC_P01_02_email_duplicado() {
        given().contentType(JSON)
                .body(new RegistroRequest("Ana", "dup@ex.com", "Pass1234", "Pass1234", true))
                .when()
                .post("/api/v1/auth/registro")
                .then()
                .statusCode(201);

        given().contentType(JSON)
                .body(new RegistroRequest("Ana2", "dup@ex.com", "Pass1234", "Pass1234", true))
                .when()
                .post("/api/v1/auth/registro")
                .then()
                .statusCode(400)
                .body("codigo", equalTo("validacion"));
    }

    /** TC-P01-03: antes de la espera no se reenvía, y la respuesta es la misma que la de un correo sin cuenta (H-15) */
    @Test
    void TC_P01_03_reenvio_antes_de_la_espera_no_envia_ni_revela_la_cuenta() throws Exception {
        given().contentType(JSON)
                .body(new RegistroRequest("Bob", "bob@ex.com", "Pass1234", "Pass1234", true))
                .when()
                .post("/api/v1/auth/registro")
                .then()
                .statusCode(201);
        mailbox.clear();

        assertEquals(reenviar("nadie@ex.com"), reenviar("bob@ex.com"));
        assertEquals(0, mailbox.entregas().size());

        pasarLaEspera();
        assertEquals("202 ", reenviar("bob@ex.com"));
        assertEquals(1, mailbox.entregas().size());
    }

    private String reenviar(String email) {
        var r = given().contentType(JSON)
                .body(new ReenviarVerificacionRequest(email))
                .post("/api/v1/auth/reenviar-verificacion");
        return r.statusCode() + " " + r.asString();
    }

    /** Como si los correos ya enviados fueran de hace dos minutos. */
    private void pasarLaEspera() throws Exception {
        try (Connection con = ds.getConnection();
                Statement st = con.createStatement()) {
            st.executeUpdate("UPDATE token_usuario SET created_at = created_at - interval '2 minutes'");
        }
    }

    /** TC-P01-04: Token expirado devuelve 410 */
    @Test
    void TC_P01_04_token_expirado_o_invalido() {
        given().contentType(JSON)
                .body(new VerificarEmailRequest("tokenFalso-que-no-existe"))
                .when()
                .post("/api/v1/auth/verificar-email")
                .then()
                .statusCode(410)
                .body("codigo", equalTo("token-invalido-o-expirado"));
    }

    /** TC-P01-05: Password no cumple política devuelve 400 */
    @Test
    void TC_P01_05_password_politica_400() {
        given().contentType(JSON)
                .body(new RegistroRequest("Carl", "carl@ex.com", "corta", "corta", true))
                .when()
                .post("/api/v1/auth/registro")
                .then()
                .statusCode(400)
                .body("codigo", equalTo("validacion"));
    }

    // =========================================================================
    // TC-P02: Login
    // =========================================================================

    /** TC-P02-01: Login exitoso tras verificar email */
    @Test
    void TC_P02_01_login_exitoso() {
        registrarYVerificar("diana@ex.com", "Diana", "Pass1234");

        given().contentType(JSON)
                .body(new LoginRequest("diana@ex.com", "Pass1234", false))
                .when()
                .post("/api/v1/auth/login")
                .then()
                .statusCode(200)
                .body("accessToken", notNullValue())
                .body("refreshToken", notNullValue())
                .body("usuario.emailVerificado", is(true));
    }

    /** TC-P02-02: Password incorrecto devuelve 401 */
    @Test
    void TC_P02_02_password_incorrecto_401() {
        registrarYVerificar("edu@ex.com", "Eduardo", "Pass1234");

        given().contentType(JSON)
                .body(new LoginRequest("edu@ex.com", "WrongPass9", false))
                .when()
                .post("/api/v1/auth/login")
                .then()
                .statusCode(401)
                .body("codigo", equalTo("credenciales-invalidas"));
    }

    /** TC-P02-03: Email inexistente devuelve 401 (anti-enumeración, mismo código) */
    @Test
    void TC_P02_03_email_inexistente_401() {
        given().contentType(JSON)
                .body(new LoginRequest("noexiste@ex.com", "Pass1234", false))
                .when()
                .post("/api/v1/auth/login")
                .then()
                .statusCode(401)
                .body("codigo", equalTo("credenciales-invalidas"));
    }

    /** TC-P02-04: Login con email no verificado devuelve 403 email-no-verificado */
    @Test
    void TC_P02_04_email_no_verificado_403() {
        given().contentType(JSON)
                .body(new RegistroRequest("Fiona", "fiona@ex.com", "Pass1234", "Pass1234", true))
                .when()
                .post("/api/v1/auth/registro")
                .then()
                .statusCode(201);

        given().contentType(JSON)
                .body(new LoginRequest("fiona@ex.com", "Pass1234", false))
                .when()
                .post("/api/v1/auth/login")
                .then()
                .statusCode(403)
                .body("codigo", equalTo("email-no-verificado"));
    }

    /** TC-P02-05: Refresh token rota correctamente */
    @Test
    void TC_P02_05_refresh_token_rotacion() {
        registrarYVerificar("greta@ex.com", "Greta", "Pass1234");

        var loginResp = given().contentType(JSON)
                .body(new LoginRequest("greta@ex.com", "Pass1234", true))
                .when()
                .post("/api/v1/auth/login")
                .then()
                .statusCode(200)
                .extract()
                .body()
                .as(TokenResponse.class);

        assertNotNull(loginResp.refreshToken());

        // Refresh
        var refreshResp = given().contentType(JSON)
                .body(new RefreshRequest(loginResp.refreshToken()))
                .when()
                .post("/api/v1/auth/refresh")
                .then()
                .statusCode(200)
                .body("accessToken", notNullValue())
                .body("refreshToken", notNullValue())
                .extract()
                .body()
                .as(TokenResponse.class);

        // Old refresh token must be invalid now
        given().contentType(JSON)
                .body(new RefreshRequest(loginResp.refreshToken()))
                .when()
                .post("/api/v1/auth/refresh")
                .then()
                .statusCode(401);
    }

    // =========================================================================
    // TC-P03: Password recovery
    // =========================================================================

    /** TC-P03-01: Recuperar con email inexistente siempre devuelve 202 */
    @Test
    void TC_P03_01_recuperar_email_inexistente_202() {
        given().contentType(JSON)
                .body(new RecuperarPasswordRequest("noexiste@ex.com"))
                .when()
                .post("/api/v1/auth/recuperar")
                .then()
                .statusCode(202);
    }

    /** TC-P03-02: Recuperar con email existente: 202 + token enviado */
    @Test
    void TC_P03_02_recuperar_email_existente_202() {
        registrarYVerificar("hugo@ex.com", "Hugo", "Pass1234");
        mailbox.clear();

        given().contentType(JSON)
                .body(new RecuperarPasswordRequest("hugo@ex.com"))
                .when()
                .post("/api/v1/auth/recuperar")
                .then()
                .statusCode(202);

        var resetTokens = mailbox.entregas().stream()
                .filter(e -> e.tipo().equals("reset"))
                .toList();
        assertEquals(1, resetTokens.size());
    }

    /** H-15 — solo vale el último enlace, no se envía otro antes de la espera y una cuenta de baja no recibe ninguno. */
    @Test
    void recuperar_respeta_la_espera_anula_el_enlace_anterior_y_omite_las_cuentas_de_baja() throws Exception {
        registrarYVerificar("ines@ex.com", "Inés", "Pass1234");
        String primero = pedirReset("ines@ex.com");
        mailbox.clear();
        recuperar("ines@ex.com");
        assertEquals(0, mailbox.entregas().size());

        pasarLaEspera();
        String segundo = pedirReset("ines@ex.com");
        assertEquals(410, restablecer(primero, "Intruso99"));
        assertEquals(204, restablecer(segundo, "NewPass99"));

        try (Connection con = ds.getConnection();
                Statement st = con.createStatement()) {
            st.executeUpdate("UPDATE usuario SET activo = false WHERE email = 'ines@ex.com'");
        }
        mailbox.clear();
        pasarLaEspera();
        recuperar("ines@ex.com");
        assertEquals(0, mailbox.entregas().size());
        assertEquals(
                0, contar("SELECT count(*) FROM token_usuario WHERE tipo = 'RESET_PASSWORD' AND usado_en IS NULL"));
    }

    @Test
    void recuperar_a_la_vez_envia_un_solo_enlace() throws Exception {
        registrarYVerificar("gael@ex.com", "Gael", "Pass1234");
        mailbox.clear();
        try (var hilos = java.util.concurrent.Executors.newFixedThreadPool(6)) {
            var respuestas = new java.util.ArrayList<java.util.concurrent.Future<?>>();
            for (int i = 0; i < 6; i++) respuestas.add(hilos.submit(() -> recuperar("gael@ex.com")));
            for (var r : respuestas) r.get();
        }
        assertEquals(1, mailbox.entregas().size());
    }

    /** TC-P03-03: Restablecer con token válido: 204 + login con nueva password */
    @Test
    void TC_P03_03_restablecer_password_exitoso() {
        registrarYVerificar("iris@ex.com", "Iris", "OldPass1");
        mailbox.clear();

        given().contentType(JSON)
                .body(new RecuperarPasswordRequest("iris@ex.com"))
                .when()
                .post("/api/v1/auth/recuperar")
                .then()
                .statusCode(202);

        var raw = mailbox.entregas().stream()
                .filter(e -> e.tipo().equals("reset"))
                .findFirst()
                .orElseThrow()
                .tokenRaw();

        given().contentType(JSON)
                .body(new RestablecerPasswordRequest(raw, "NewPass99", "NewPass99"))
                .when()
                .post("/api/v1/auth/restablecer")
                .then()
                .statusCode(204);

        // Login with new password
        given().contentType(JSON)
                .body(new LoginRequest("iris@ex.com", "NewPass99", false))
                .when()
                .post("/api/v1/auth/login")
                .then()
                .statusCode(200);
    }

    /** TC-P03-04: Restablecer con token inválido devuelve 410 */
    @Test
    void TC_P03_04_restablecer_token_invalido_410() {
        given().contentType(JSON)
                .body(new RestablecerPasswordRequest("tokenFalso999", "NewPass99", "NewPass99"))
                .when()
                .post("/api/v1/auth/restablecer")
                .then()
                .statusCode(410)
                .body("codigo", equalTo("token-invalido-o-expirado"));
    }

    // =========================================================================
    // TC-P04: Profile
    // =========================================================================

    /** TC-P04-01: Leer perfil autenticado */
    @Test
    void TC_P04_01_leer_perfil() {
        registrarYVerificar("juana@ex.com", "Juana", "Pass1234");

        String token = loginAndGetToken("juana@ex.com", "Pass1234");

        given().header("Authorization", "Bearer " + token)
                .when()
                .get("/api/v1/perfil")
                .then()
                .statusCode(200)
                .body("email", equalTo("juana@ex.com"))
                .body("nombre", equalTo("Juana"));
    }

    /** TC-P04-02: Leer perfil sin token devuelve 401 */
    @Test
    void TC_P04_02_perfil_sin_token_401() {
        given().when().get("/api/v1/perfil").then().statusCode(401);
    }

    /** TC-P04-03: Actualizar nombre del perfil */
    @Test
    void TC_P04_03_actualizar_nombre_perfil() {
        registrarYVerificar("karl@ex.com", "Karl", "Pass1234");
        String token = loginAndGetToken("karl@ex.com", "Pass1234");

        given().contentType(JSON)
                .header("Authorization", "Bearer " + token)
                .body(new PerfilActualizarRequest("Karl Updated", "karl@ex.com"))
                .when()
                .put("/api/v1/perfil")
                .then()
                .statusCode(200)
                .body("nombre", equalTo("Karl Updated"));
    }

    /** TC-P04-04: Cambiar contraseña con password actual correcto */
    @Test
    void TC_P04_04_cambiar_password_exitoso() {
        registrarYVerificar("lena@ex.com", "Lena", "Pass1234");
        String token = loginAndGetToken("lena@ex.com", "Pass1234");

        given().contentType(JSON)
                .header("Authorization", "Bearer " + token)
                .body(new PasswordCambiarRequest("Pass1234", "NewPass99", "NewPass99"))
                .when()
                .put("/api/v1/perfil/password")
                .then()
                .statusCode(204);

        // Old password must not work anymore
        given().contentType(JSON)
                .body(new LoginRequest("lena@ex.com", "Pass1234", false))
                .when()
                .post("/api/v1/auth/login")
                .then()
                .statusCode(401);

        // New password works
        given().contentType(JSON)
                .body(new LoginRequest("lena@ex.com", "NewPass99", false))
                .when()
                .post("/api/v1/auth/login")
                .then()
                .statusCode(200);
    }

    /** TC-P04-05: Cambiar contraseña con password actual incorrecto devuelve 401 */
    @Test
    void TC_P04_05_cambiar_password_incorrecto_401() {
        registrarYVerificar("mario@ex.com", "Mario", "Pass1234");
        String token = loginAndGetToken("mario@ex.com", "Pass1234");

        given().contentType(JSON)
                .header("Authorization", "Bearer " + token)
                .body(new PasswordCambiarRequest("WrongPass9", "NewPass99", "NewPass99"))
                .when()
                .put("/api/v1/perfil/password")
                .then()
                .statusCode(401);
    }

    // =========================================================================
    // Helpers
    // =========================================================================

    private void registrarYVerificar(String email, String nombre, String password) {
        given().contentType(JSON)
                .body(new RegistroRequest(nombre, email, password, password, true))
                .when()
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
                .when()
                .post("/api/v1/auth/verificar-email")
                .then()
                .statusCode(204);
    }

    private String loginAndGetToken(String email, String password) {
        return given().contentType(JSON)
                .body(new LoginRequest(email, password, false))
                .when()
                .post("/api/v1/auth/login")
                .then()
                .statusCode(200)
                .extract()
                .path("accessToken");
    }

    // =========================================================================
    // Cambio de correo
    // =========================================================================

    @Test
    void cambio_de_correo_se_aplica_al_confirmar_y_cierra_las_sesiones() {
        registrarYVerificar("nora@ex.com", "Nora", "Pass1234");
        TokenResponse sesion = login("nora@ex.com");
        String raw = pedirCambioEmail(sesion.accessToken(), "nora.nueva@ex.com");

        // Hasta confirmar, el correo anterior sigue valiendo y el nuevo no.
        login("nora@ex.com");
        intentarLogin("nora.nueva@ex.com").statusCode(401);

        verificar(raw).statusCode(204);

        login("nora.nueva@ex.com");
        intentarLogin("nora@ex.com").statusCode(401);
        refrescar(sesion.refreshToken()).statusCode(401);
        verificar(raw).statusCode(410).body("codigo", equalTo("token-invalido-o-expirado"));
    }

    @Test
    void cambio_de_correo_ocupado_mientras_tanto_409_y_no_cambia_nada() {
        registrarYVerificar("olga@ex.com", "Olga", "Pass1234");
        String raw = pedirCambioEmail(login("olga@ex.com").accessToken(), "disputado@ex.com");
        mailbox.clear();
        registrarYVerificar("disputado@ex.com", "Otra persona", "Pass1234");

        verificar(raw).statusCode(409).body("codigo", equalTo("email-ya-registrado"));

        login("olga@ex.com");
    }

    /** El correo se ocupa justo entre la comprobación y el UPDATE: decide la UNIQUE y el error es el mismo. */
    @Test
    void cambio_de_correo_ocupado_a_la_vez_409() throws Exception {
        registrarYVerificar("sara@ex.com", "Sara", "Pass1234");
        String raw = pedirCambioEmail(login("sara@ex.com").accessToken(), "carrera@ex.com");
        try (Connection otra = ds.getConnection();
                var hilo = java.util.concurrent.Executors.newSingleThreadExecutor()) {
            otra.setAutoCommit(false);
            try (Statement st = otra.createStatement()) {
                st.executeUpdate(
                        "INSERT INTO usuario (nombre, email, password_hash) VALUES ('X', 'carrera@ex.com', 'x')");
            }
            var respuesta = hilo.submit(() -> verificar(raw).extract());
            long limite = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(10);
            while (contar("SELECT count(*) FROM pg_stat_activity WHERE wait_event_type = 'Lock' "
                                    + "AND query ILIKE 'update usuario%'")
                            == 0
                    && System.nanoTime() < limite) {
                Thread.sleep(20);
            }
            otra.commit();
            assertEquals(409, respuesta.get().statusCode());
            assertEquals("email-ya-registrado", respuesta.get().path("codigo"));
        }
        login("sara@ex.com");
    }

    /** El enlace de restablecer se envió al correo anterior: tras el cambio ya no debe abrir la cuenta. */
    @Test
    void cambio_de_correo_anula_los_enlaces_de_restablecer_pendientes() {
        registrarYVerificar("tere@ex.com", "Tere", "Pass1234");
        String cambio = pedirCambioEmail(login("tere@ex.com").accessToken(), "tere.nueva@ex.com");
        given().contentType(JSON)
                .body(new RecuperarPasswordRequest("tere@ex.com"))
                .post("/api/v1/auth/recuperar")
                .then()
                .statusCode(202);
        String reset = mailbox.entregas().stream()
                .filter(e -> e.tipo().equals("reset"))
                .findFirst()
                .orElseThrow()
                .tokenRaw();

        verificar(cambio).statusCode(204);

        given().contentType(JSON)
                .body(new RestablecerPasswordRequest(reset, "NewPass99", "NewPass99"))
                .post("/api/v1/auth/restablecer")
                .then()
                .statusCode(410)
                .body("codigo", equalTo("token-invalido-o-expirado"));
        login("tere.nueva@ex.com");
    }

    /** Un segundo pedido anula el enlace del primero: solo vale el último correo indicado. */
    @Test
    void cambio_de_correo_repetido_anula_el_enlace_anterior() {
        registrarYVerificar("pia@ex.com", "Pía", "Pass1234");
        String acceso = login("pia@ex.com").accessToken();
        String primero = pedirCambioEmail(acceso, "errata@ex.com");
        String segundo = pedirCambioEmail(acceso, "pia.nueva@ex.com");

        verificar(primero).statusCode(410);
        verificar(segundo).statusCode(204);
        login("pia.nueva@ex.com");
    }

    // =========================================================================
    // H-6.3 — cambiar la contraseña anula los enlaces pendientes
    // =========================================================================

    private void recuperar(String email) {
        given().contentType(JSON)
                .body(new RecuperarPasswordRequest(email))
                .post("/api/v1/auth/recuperar")
                .then()
                .statusCode(202);
    }

    private String pedirReset(String email) {
        mailbox.clear();
        recuperar(email);
        return mailbox.entregas().getFirst().tokenRaw();
    }

    private int restablecer(String enlace, String password) {
        return given().contentType(JSON)
                .body(new RestablecerPasswordRequest(enlace, password, password))
                .post("/api/v1/auth/restablecer")
                .statusCode();
    }

    @Test
    void restablecer_la_contrasena_anula_los_demas_enlaces() throws Exception {
        registrarYVerificar("noa@ex.com", "Noa", "Pass1234");
        String cambio = pedirCambioEmail(login("noa@ex.com").accessToken(), "intruso@ex.com");
        String primero = pedirReset("noa@ex.com");
        pasarLaEspera();
        String segundo = pedirReset("noa@ex.com");

        assertEquals(204, restablecer(segundo, "NewPass99"));

        assertEquals(410, restablecer(primero, "Intruso99"));
        verificar(cambio).statusCode(410);
    }

    @Test
    void cambiar_la_contrasena_en_el_perfil_anula_los_enlaces_pendientes() {
        registrarYVerificar("leo@ex.com", "Leo", "Pass1234");
        String acceso = login("leo@ex.com").accessToken();
        String cambio = pedirCambioEmail(acceso, "intruso2@ex.com");
        String reset = pedirReset("leo@ex.com");

        given().header("Authorization", "Bearer " + acceso)
                .contentType(JSON)
                .body(new PasswordCambiarRequest("Pass1234", "NewPass99", "NewPass99"))
                .put("/api/v1/perfil/password")
                .then()
                .statusCode(204);

        assertEquals(410, restablecer(reset, "Intruso99"));
        verificar(cambio).statusCode(410);
    }

    // =========================================================================
    // Cierre de sesión y refresco
    // =========================================================================

    @Test
    void logout_revoca_el_refresh_aunque_el_acceso_haya_caducado() {
        registrarYVerificar("quim@ex.com", "Quim", "Pass1234");
        TokenResponse sesion = login("quim@ex.com");
        String caducado = io.smallrye.jwt.build.Jwt.issuer("https://propuestas-api.local")
                .upn("quim@ex.com")
                .groups("USUARIO")
                .issuedAt(1_000_000_000L)
                .expiresAt(1_000_003_600L)
                .sign();
        given().header("Authorization", "Bearer " + caducado)
                .get("/api/v1/perfil")
                .then()
                .statusCode(401);

        logout(sesion.refreshToken(), caducado).statusCode(204);

        refrescar(sesion.refreshToken()).statusCode(401);
    }

    /** La respuesta es la misma exista o no el token, y un token desconocido no escribe en la bitácora. */
    @Test
    void logout_no_revela_si_el_token_existia() throws Exception {
        long antes = contar("SELECT count(*) FROM log_actividad WHERE evento = 'auth.logout'");
        logout("no-existe", null).statusCode(204);
        assertEquals(antes, contar("SELECT count(*) FROM log_actividad WHERE evento = 'auth.logout'"));
    }

    /** H-10 — un enlace de un solo uso se gasta una vez, también si llegan varias peticiones a la vez. */
    @Test
    void enlace_de_un_solo_uso_gastado_a_la_vez_solo_vale_una_vez() throws Exception {
        for (int ronda = 0; ronda < 5; ronda++) {
            String email = "vera" + ronda + "@ex.com";
            mailbox.clear();
            given().contentType(JSON)
                    .body(new RegistroRequest("Vera", email, "Pass1234", "Pass1234", true))
                    .post("/api/v1/auth/registro")
                    .then()
                    .statusCode(201);
            String enlace = mailbox.entregas().getFirst().tokenRaw();
            int n = 8;
            var salida = new java.util.concurrent.CountDownLatch(1);
            try (var hilos = java.util.concurrent.Executors.newFixedThreadPool(n)) {
                var respuestas = new java.util.ArrayList<java.util.concurrent.Future<Integer>>();
                for (int i = 0; i < n; i++) {
                    respuestas.add(hilos.submit(() -> {
                        salida.await();
                        return verificar(enlace).extract().statusCode();
                    }));
                }
                salida.countDown();
                var estados = new java.util.ArrayList<Integer>();
                for (var r : respuestas) estados.add(r.get());
                assertEquals(1, java.util.Collections.frequency(estados, 204), estados.toString());
                assertEquals(n - 1, java.util.Collections.frequency(estados, 410), estados.toString());
            }
        }
    }

    @Test
    void refresco_simultaneo_deja_un_solo_token_valido() throws Exception {
        registrarYVerificar("rita@ex.com", "Rita", "Pass1234");
        for (int ronda = 0; ronda < 5; ronda++) {
            String refresh = login("rita@ex.com").refreshToken();
            int n = 8;
            var salida = new java.util.concurrent.CountDownLatch(1);
            try (var hilos = java.util.concurrent.Executors.newFixedThreadPool(n)) {
                var respuestas = new java.util.ArrayList<java.util.concurrent.Future<Integer>>();
                for (int i = 0; i < n; i++) {
                    respuestas.add(hilos.submit(() -> {
                        salida.await();
                        return refrescar(refresh).extract().statusCode();
                    }));
                }
                salida.countDown();
                int ok = 0;
                for (var r : respuestas) {
                    int estado = r.get();
                    if (estado == 200) ok++;
                    else assertEquals(401, estado);
                }
                assertEquals(1, ok, "solo una petición puede ganar");
            }
            assertEquals(1, contar("SELECT count(*) FROM refresh_token WHERE revocado_en IS NULL"));
            try (Connection con = ds.getConnection();
                    Statement st = con.createStatement()) {
                st.executeUpdate("DELETE FROM refresh_token");
            }
        }
    }

    private String pedirCambioEmail(String acceso, String nuevo) {
        given().contentType(JSON)
                .header("Authorization", "Bearer " + acceso)
                .body(new PerfilActualizarRequest("Nombre", nuevo))
                .put("/api/v1/perfil")
                .then()
                .statusCode(200);
        return mailbox.entregas().stream()
                .filter(e -> e.destinatario().equals(nuevo))
                .reduce((a, b) -> b)
                .orElseThrow()
                .tokenRaw();
    }

    private io.restassured.response.ValidatableResponse verificar(String token) {
        return given().contentType(JSON)
                .body(new VerificarEmailRequest(token))
                .post("/api/v1/auth/verificar-email")
                .then();
    }

    private io.restassured.response.ValidatableResponse refrescar(String refreshToken) {
        return given().contentType(JSON)
                .body(new RefreshRequest(refreshToken))
                .post("/api/v1/auth/refresh")
                .then();
    }

    private io.restassured.response.ValidatableResponse logout(String refreshToken, String acceso) {
        var peticion = given().contentType(JSON).body(new RefreshRequest(refreshToken));
        if (acceso != null) peticion.header("Authorization", "Bearer " + acceso);
        return peticion.post("/api/v1/auth/logout").then();
    }

    private io.restassured.response.ValidatableResponse intentarLogin(String email) {
        return given().contentType(JSON)
                .body(new LoginRequest(email, "Pass1234", false))
                .post("/api/v1/auth/login")
                .then();
    }

    private TokenResponse login(String email) {
        return intentarLogin(email).statusCode(200).extract().as(TokenResponse.class);
    }

    private long contar(String sql) throws Exception {
        try (Connection con = ds.getConnection();
                Statement st = con.createStatement();
                var rs = st.executeQuery(sql)) {
            rs.next();
            return rs.getLong(1);
        }
    }
}
