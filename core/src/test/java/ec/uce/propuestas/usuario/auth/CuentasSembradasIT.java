package ec.uce.propuestas.usuario.auth;

import static io.restassured.RestAssured.given;
import static io.restassured.http.ContentType.JSON;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import ec.uce.propuestas.support.CuentasDePrueba;
import ec.uce.propuestas.usuario.auth.dto.AceptarInvitacionRequest;
import ec.uce.propuestas.usuario.auth.dto.LoginRequest;
import ec.uce.propuestas.usuario.auth.dto.PasswordCambiarRequest;
import ec.uce.propuestas.usuario.auth.dto.RefreshRequest;
import ec.uce.propuestas.usuario.auth.dto.RestablecerPasswordRequest;
import io.quarkus.arc.ClientProxy;
import io.quarkus.runtime.StartupEvent;
import io.quarkus.test.junit.QuarkusTest;
import io.restassured.response.Response;
import jakarta.inject.Inject;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import javax.sql.DataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Cuentas de prueba y contraseñas públicas: en producción ningún administrador entra con una (plan 059). */
@QuarkusTest
class CuentasSembradasIT {

    private static final String ADMIN = CuentasSembradas.ADMIN;
    private static final String JOHN = CuentasDePrueba.JOHN;
    private static final String ANA = CuentasDePrueba.ANA;
    private static final String OTRO = "otro.admin@uce.edu.ec";
    private static final String PUBLICA_DEMO = "User123123";
    private static final String NUEVA = "ClaveNueva2026";
    private static final Optional<String> SIN = Optional.empty();

    @Inject
    CuentasSembradas cuentas;

    @Inject
    AuthService auth;

    @Inject
    RecordingEnviadorCorreo correo;

    @Inject
    DataSource ds;

    private final Logger logger = Logger.getLogger(CuentasSembradas.class.getName());
    private final List<String> avisos = new ArrayList<>();
    private final Handler captura = new Handler() {
        @Override
        public void publish(LogRecord registro) {
            if (registro.getLevel().intValue() >= Level.WARNING.intValue()) {
                avisos.add(new org.jboss.logmanager.formatters.PatternFormatter("%s").format(registro));
            }
        }

        @Override
        public void flush() {}

        @Override
        public void close() {}
    };

    /** Deja las tres cuentas como las crea el script (la tabla es compartida con otras clases). */
    @BeforeEach
    void sembrar() throws SQLException {
        restaurar();
        logger.addHandler(captura);
    }

    @AfterEach
    void limpiar() throws SQLException {
        logger.removeHandler(captura);
        configurar(false, SIN);
        restaurar();
    }

    private void restaurar() throws SQLException {
        ejecutar("TRUNCATE usuario CASCADE");
        CuentasDePrueba.crear(ds);
    }

    /** Lo que Core tendría con ese perfil y esa SEED_ADMIN_PASSWORD, sin reiniciarlo. */
    private void configurar(boolean prod, Optional<String> claveAdmin) {
        ClientProxy.unwrap(auth).prod = prod;
        ClientProxy.unwrap(cuentas).claveAdmin = claveAdmin;
    }

    private void arrancar(boolean prod, Optional<String> claveAdmin) {
        configurar(prod, claveAdmin);
        cuentas.alArrancar(new StartupEvent());
    }

    @Test
    void fuera_de_prod_las_tres_cuentas_entran_con_su_clave_publica() {
        arrancar(false, SIN);
        assertEquals("SUPER_ADMIN", login(ADMIN, "admin").path("usuario.rol"));
        assertEquals("USUARIO", login(JOHN, PUBLICA_DEMO).path("usuario.rol"));
        assertEquals("USUARIO", login(ANA, PUBLICA_DEMO).path("usuario.rol"));
        assertEquals(List.of(), avisos);
    }

    @Test
    void repetir_el_script_no_cambia_una_cuenta_que_ya_existe() throws SQLException {
        ejecutar("UPDATE usuario SET password_hash = 'otro', nombre = 'Otra', activo = FALSE, email = 'Ana@gmail.com'"
                + " WHERE email = '" + ANA + "'");
        CuentasDePrueba.crear(ds);
        assertEquals("otro", hash("Ana@gmail.com"));
        assertEquals("", hash(ANA));
    }

    /** Quien se registró antes con ese correo no es el administrador: el script no puede decir que todo fue bien. */
    @Test
    void el_script_falla_y_no_crea_nada_si_no_queda_un_administrador_util() throws SQLException {
        for (String defecto : List.of("rol = 'USUARIO'", "activo = FALSE", "email_verificado = FALSE")) {
            restaurar();
            ejecutar("DELETE FROM usuario WHERE email <> '" + ADMIN + "'");
            ejecutar("UPDATE usuario SET " + defecto);
            var error = assertThrows(IllegalStateException.class, () -> CuentasDePrueba.crear(ds));
            assertTrue(error.getMessage().contains("SUPER_ADMIN activo y verificado"), error.getMessage());
            assertEquals("1", leer("SELECT count(*) FROM usuario"), defecto);
        }
    }

    /** La clave de SEED_ADMIN_PASSWORD la cifra PostgreSQL en el script; Core tiene que reconocer ese hash. */
    @Test
    void el_script_admite_otra_clave_para_el_administrador() throws SQLException {
        ejecutar("DELETE FROM usuario WHERE email = '" + ADMIN + "'");
        CuentasDePrueba.crear(ds, "Ob'ra ñ 2026");

        arrancar(true, SIN);

        assertEquals(200, login(ADMIN, "Ob'ra ñ 2026").statusCode());
        assertEquals(401, login(ADMIN, "admin").statusCode());
    }

    @Test
    void solo_admin_crea_al_administrador_y_no_toca_las_otras_cuentas() throws SQLException {
        ejecutar("TRUNCATE usuario CASCADE");
        CuentasDePrueba.crearSoloAdmin(ds);
        assertEquals(ADMIN, leer("SELECT string_agg(email, ',') FROM usuario"));

        restaurar();
        ejecutar("DELETE FROM usuario WHERE email = '" + ADMIN + "'");
        String antes = leer("SELECT string_agg(to_jsonb(u)::text, ',' ORDER BY id) FROM usuario u");
        CuentasDePrueba.crearSoloAdmin(ds);
        assertEquals(
                antes,
                leer("SELECT string_agg(to_jsonb(u)::text, ',' ORDER BY id) FROM usuario u WHERE email <> '" + ADMIN
                        + "'"));
        assertEquals("1", leer("SELECT count(*) FROM usuario WHERE email = '" + ADMIN + "'"));
    }

    @Test
    void en_prod_solo_se_rechaza_al_administrador_y_no_se_escribe_nada() throws SQLException {
        String refresh = login(ADMIN, "admin").path("refreshToken");
        String antes = leer("SELECT to_jsonb(u)::text FROM usuario u WHERE email = '" + ADMIN + "'");

        arrancar(true, SIN);

        String mensaje = assertClavePublica(login(ADMIN, "admin")).path("mensaje");
        assertTrue(mensaje.contains("recuperación") && mensaje.contains("SEED_ADMIN_PASSWORD"), mensaje);
        assertClavePublica(refresh(refresh));
        assertEquals(401, login(ADMIN, "otraClave1").statusCode(), "sin la clave correcta no se revela nada");
        assertEquals(200, login(JOHN, PUBLICA_DEMO).statusCode());
        assertEquals(200, login(ANA, PUBLICA_DEMO).statusCode());
        assertEquals(antes, leer("SELECT to_jsonb(u)::text FROM usuario u WHERE email = '" + ADMIN + "'"));
    }

    @Test
    void en_prod_el_administrador_que_vuelve_a_una_clave_publica_no_entra_y_puede_recuperarse() {
        arrancar(true, Optional.of(NUEVA));
        given().contentType(JSON)
                .auth()
                .oauth2(login(ADMIN, NUEVA).path("accessToken"))
                .body(new PasswordCambiarRequest(NUEVA, PUBLICA_DEMO, PUBLICA_DEMO))
                .put("/api/v1/perfil/password")
                .then()
                .statusCode(204);
        assertClavePublica(login(ADMIN, PUBLICA_DEMO));

        restablecer(ADMIN, PUBLICA_DEMO);
        assertClavePublica(login(ADMIN, PUBLICA_DEMO));
        restablecer(ADMIN, "ClavePropia1");
        assertEquals(200, login(ADMIN, "ClavePropia1").statusCode());
    }

    @Test
    void en_prod_john_con_otro_correo_y_ascendido_no_entra_ni_renueva() throws SQLException {
        configurar(true, SIN);
        ejecutar("UPDATE usuario SET email = 'john.doe@uce.edu.ec' WHERE email = '" + JOHN + "'");
        String refresh = login("john.doe@uce.edu.ec", PUBLICA_DEMO).path("refreshToken");
        ejecutar("UPDATE usuario SET rol = 'SUPER_ADMIN' WHERE email = 'john.doe@uce.edu.ec'");

        assertClavePublica(refresh(refresh));
        assertClavePublica(login("john.doe@uce.edu.ec", PUBLICA_DEMO));
    }

    @Test
    void en_prod_otro_administrador_invitado_no_entra_con_una_clave_publica() {
        arrancar(true, Optional.of(NUEVA));
        given().contentType(JSON)
                .auth()
                .oauth2(login(ADMIN, NUEVA).path("accessToken"))
                .body(Map.of("nombre", "Otro", "email", OTRO, "rol", "SUPER_ADMIN"))
                .post("/api/v1/admin/usuarios")
                .then()
                .statusCode(201);
        given().contentType(JSON)
                .body(new AceptarInvitacionRequest(enlace("invitacion", OTRO), PUBLICA_DEMO, PUBLICA_DEMO, true))
                .post("/api/v1/auth/aceptar-invitacion")
                .then()
                .statusCode(204);

        assertClavePublica(login(OTRO, PUBLICA_DEMO));
    }

    @Test
    void con_variable_reemplaza_solo_la_clave_del_administrador_y_corta_sus_sesiones() throws SQLException {
        for (boolean prod : new boolean[] {true, false}) {
            configurar(false, SIN);
            restaurar();
            String refreshPrevio = login(ADMIN, "admin").path("refreshToken");

            arrancar(prod, Optional.of(NUEVA));

            assertEquals(401, login(ADMIN, "admin").statusCode());
            assertEquals(200, login(ADMIN, NUEVA).statusCode());
            assertEquals(401, refresh(refreshPrevio).statusCode());
            assertEquals(200, login(JOHN, PUBLICA_DEMO).statusCode());

            // Un segundo arranque con otra clave no toca la que ya es propia.
            arrancar(prod, Optional.of("OtraClave2027"));
            assertEquals(200, login(ADMIN, NUEVA).statusCode());
        }
        assertEquals(List.of(), avisos);
    }

    /** Dar de baja una cuenta se respeta: ni el arranque ni un intento de entrar la reactivan. */
    @Test
    void una_cuenta_dada_de_baja_sigue_de_baja() throws SQLException {
        ejecutar("UPDATE usuario SET activo = FALSE");

        arrancar(true, Optional.of(NUEVA));

        assertEquals("cuenta-desactivada", login(ADMIN, NUEVA).path("codigo"));
        assertEquals("cuenta-desactivada", login(JOHN, PUBLICA_DEMO).path("codigo"));
        assertEquals("0", leer("SELECT count(*) FROM usuario WHERE activo"));
    }

    @Test
    void una_variable_invalida_o_publica_no_se_usa_y_se_avisa() {
        for (String mala : List.of("corta1", PUBLICA_DEMO)) {
            avisos.clear();
            arrancar(true, Optional.of(mala));
            assertClavePublica(login(ADMIN, "admin"));
            assertEquals(1, avisos.size(), avisos.toString());
            String aviso = avisos.getFirst();
            assertTrue(aviso.contains(ADMIN) && aviso.contains("SEED_ADMIN_PASSWORD"), aviso);
            assertFalse(aviso.contains("$2a$") || aviso.contains(mala), aviso);
        }
    }

    /** Una cuenta inactiva no renueva aunque su token de refresco no esté revocado. */
    @Test
    void cuenta_inactiva_no_renueva_un_token_vigente() throws SQLException {
        String refresh = login(JOHN, PUBLICA_DEMO).path("refreshToken");
        ejecutar("UPDATE usuario SET activo = FALSE WHERE email = '" + JOHN + "'");
        Response rechazado = refresh(refresh);
        assertEquals(403, rechazado.statusCode());
        assertEquals("cuenta-desactivada", rechazado.path("codigo"));
    }

    @Test
    void dos_replicas_a_la_vez_reemplazan_la_clave_una_sola_vez() throws Exception {
        configurar(true, Optional.of(NUEVA));
        var salida = new CountDownLatch(1);
        try (var pool = Executors.newFixedThreadPool(2)) {
            List<Future<Void>> replicas = new ArrayList<>();
            for (int i = 0; i < 2; i++) {
                replicas.add(pool.submit(() -> {
                    salida.await();
                    cuentas.alArrancar(new StartupEvent());
                    return null;
                }));
            }
            salida.countDown();
            for (var replica : replicas) replica.get();
        }
        assertEquals(200, login(ADMIN, NUEVA).statusCode());
    }

    private static Response assertClavePublica(Response respuesta) {
        assertEquals(403, respuesta.statusCode(), respuesta.asString());
        assertEquals("clave-publica", respuesta.path("codigo"));
        return respuesta;
    }

    private void restablecer(String email, String clave) {
        correo.clear();
        given().contentType(JSON).body(Map.of("email", email)).post("/api/v1/auth/recuperar");
        given().contentType(JSON)
                .body(new RestablecerPasswordRequest(enlace("reset", email), clave, clave))
                .post("/api/v1/auth/restablecer")
                .then()
                .statusCode(204);
    }

    private String enlace(String tipo, String email) {
        return correo.entregas().stream()
                .filter(e -> e.tipo().equals(tipo) && e.destinatario().equals(email))
                .toList()
                .getLast()
                .tokenRaw();
    }

    private static Response login(String email, String clave) {
        return given().contentType(JSON)
                .body(new LoginRequest(email, clave, false))
                .post("/api/v1/auth/login");
    }

    private static Response refresh(String token) {
        return given().contentType(JSON).body(new RefreshRequest(token)).post("/api/v1/auth/refresh");
    }

    /** Vacío si no hay ninguna cuenta con ese correo. */
    private String hash(String email) throws SQLException {
        return leer("SELECT password_hash FROM usuario WHERE email = '" + email + "'");
    }

    private String leer(String sql) throws SQLException {
        try (Connection con = ds.getConnection();
                Statement st = con.createStatement();
                var rs = st.executeQuery(sql)) {
            return rs.next() ? rs.getString(1) : "";
        }
    }

    private void ejecutar(String sql) throws SQLException {
        try (Connection con = ds.getConnection();
                Statement st = con.createStatement()) {
            st.execute(sql);
        }
    }
}
