package ec.uce.propuestas.usuario.auth;

import static io.restassured.RestAssured.given;
import static io.restassured.http.ContentType.JSON;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import ec.uce.propuestas.usuario.auth.dto.LoginRequest;
import ec.uce.propuestas.usuario.auth.dto.RefreshRequest;
import io.quarkus.runtime.StartupEvent;
import io.quarkus.test.junit.QuarkusTest;
import io.restassured.response.Response;
import jakarta.inject.Inject;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import javax.sql.DataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Cuentas de V004: la clave pública se reemplaza o, en producción, la cuenta queda desactivada. */
@QuarkusTest
class CuentasSembradasIT {

    private static final String ADMIN = "admin@uce.edu.ec";
    private static final String JOHN = "john@uce.edu.ec";
    private static final String ANA = "ana@gmail.com";
    private static final String PUBLICA_DEMO = "User123123";
    private static final String NUEVA = "ClaveNueva2026";
    private static final Optional<String> SIN = Optional.empty();

    @Inject
    CuentasSembradas cuentas;

    @Inject
    PasswordService passwords;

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

    /** Deja las tres cuentas como V004 (otras clases truncan la tabla compartida). */
    @BeforeEach
    void sembrar() throws SQLException {
        restaurar();
        logger.addHandler(captura);
    }

    @AfterEach
    void limpiar() throws SQLException {
        logger.removeHandler(captura);
        restaurar();
    }

    private void restaurar() throws SQLException {
        ejecutar("INSERT INTO usuario (nombre, email, password_hash, rol, email_verificado, activo) VALUES"
                + " ('John Doe', '" + JOHN + "', '" + CuentasSembradas.HASH_DEMO + "', 'USUARIO', TRUE, TRUE),"
                + " ('Ana de Armas', '" + ANA + "', '" + CuentasSembradas.HASH_DEMO + "', 'USUARIO', TRUE, TRUE),"
                + " ('Admin', '" + ADMIN + "', '" + CuentasSembradas.HASH_ADMIN + "', 'SUPER_ADMIN', TRUE, TRUE)"
                + " ON CONFLICT (email) DO UPDATE SET password_hash = EXCLUDED.password_hash, activo = TRUE");
    }

    @Test
    void los_hashes_publicos_son_los_de_V004() throws Exception {
        try (var in = getClass().getResourceAsStream("/db/migration/V004__seed_escenarios.sql")) {
            String sql = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            assertTrue(sql.contains("'" + ADMIN + "', '" + CuentasSembradas.HASH_ADMIN + "'"));
            assertTrue(sql.contains("'" + JOHN + "', '" + CuentasSembradas.HASH_DEMO + "'"));
            assertTrue(sql.contains("'" + ANA + "', '" + CuentasSembradas.HASH_DEMO + "'"));
        }
        assertTrue(passwords.verify("admin", CuentasSembradas.HASH_ADMIN));
        assertTrue(passwords.verify(PUBLICA_DEMO, CuentasSembradas.HASH_DEMO));
    }

    @Test
    void con_variable_reemplaza_la_clave_activa_la_cuenta_y_corta_sesiones_previas() throws SQLException {
        for (boolean prod : new boolean[] {true, false}) {
            restaurar();
            String refreshPrevio = login(ADMIN, "admin").path("refreshToken");
            ejecutar("UPDATE usuario SET activo = FALSE WHERE email = '" + ADMIN + "'");

            cuentas.aplicar(prod, Optional.of(NUEVA), Optional.of(NUEVA), Optional.of(NUEVA));

            assertEquals(401, login(ADMIN, "admin").statusCode());
            assertEquals(200, login(ADMIN, NUEVA).statusCode());
            assertEquals(200, login(JOHN, NUEVA).statusCode());
            assertEquals(200, login(ANA, NUEVA).statusCode());
            assertEquals(401, refresh(refreshPrevio).statusCode());
        }
        assertEquals(List.of(), avisos);
    }

    @Test
    void sin_variable_en_prod_desactiva_avisa_y_no_permite_login_ni_refresco() throws SQLException {
        String refresh = login(ADMIN, "admin").path("refreshToken");

        cuentas.aplicar(true, SIN, SIN, SIN);

        Response rechazado = login(ADMIN, "admin");
        assertEquals(403, rechazado.statusCode());
        assertEquals("cuenta-desactivada", rechazado.path("codigo"));
        assertEquals(403, login(JOHN, PUBLICA_DEMO).statusCode());
        assertEquals(403, login(ANA, PUBLICA_DEMO).statusCode());
        assertEquals(401, refresh(refresh).statusCode());
        assertEquals(3, avisos.size(), avisos.toString());
        assertAviso(0, ADMIN, "SEED_ADMIN_PASSWORD");
        assertAviso(1, JOHN, "SEED_JOHN_PASSWORD");
        assertAviso(2, ANA, "SEED_ANA_PASSWORD");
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
    void sin_variable_fuera_de_prod_el_arranque_no_cambia_nada() {
        cuentas.alArrancar(new StartupEvent());
        assertEquals(200, login(ADMIN, "admin").statusCode());
        assertEquals(200, login(JOHN, PUBLICA_DEMO).statusCode());
        assertEquals(200, login(ANA, PUBLICA_DEMO).statusCode());
        assertEquals(List.of(), avisos);
    }

    @Test
    void cuenta_con_clave_ya_cambiada_no_se_toca() throws SQLException {
        String propio = passwords.hash("ClavePropia1");
        ejecutar("UPDATE usuario SET password_hash = '" + propio + "' WHERE email IN ('" + ADMIN + "', '" + JOHN
                + "', '" + ANA + "')");

        cuentas.aplicar(true, SIN, Optional.of(NUEVA), SIN);

        assertEquals(propio, hash(ADMIN));
        assertEquals(200, login(ADMIN, "ClavePropia1").statusCode());
        assertEquals(200, login(JOHN, "ClavePropia1").statusCode());
        assertEquals(401, login(JOHN, NUEVA).statusCode());
        assertEquals(List.of(), avisos);
    }

    @Test
    void clave_invalida_o_publica_desactiva_en_prod_y_solo_avisa_en_dev() throws SQLException {
        cuentas.aplicar(false, Optional.of("corta1"), Optional.of(PUBLICA_DEMO), SIN);
        assertEquals(200, login(ADMIN, "admin").statusCode());
        assertEquals(200, login(JOHN, PUBLICA_DEMO).statusCode());
        assertEquals(2, avisos.size(), avisos.toString());

        avisos.clear();
        cuentas.aplicar(true, Optional.of("corta1"), Optional.of(PUBLICA_DEMO), Optional.of(NUEVA));
        assertEquals(403, login(ADMIN, "admin").statusCode());
        assertEquals(403, login(JOHN, PUBLICA_DEMO).statusCode());
        assertEquals(200, login(ANA, NUEVA).statusCode());
        assertEquals(2, avisos.size(), avisos.toString());
        assertAviso(0, ADMIN, "SEED_ADMIN_PASSWORD");
        assertAviso(1, JOHN, "SEED_JOHN_PASSWORD");
    }

    @Test
    void arranque_repetido_conserva_la_clave_y_recupera_una_cuenta_desactivada() throws SQLException {
        cuentas.aplicar(true, SIN, SIN, SIN);
        cuentas.aplicar(true, SIN, SIN, SIN);
        assertEquals(403, login(ADMIN, "admin").statusCode());
        assertEquals(6, avisos.size(), avisos.toString());

        cuentas.aplicar(true, Optional.of(NUEVA), SIN, SIN);
        String guardado = hash(ADMIN);
        assertNotEquals(CuentasSembradas.HASH_ADMIN, guardado);
        cuentas.aplicar(true, Optional.of("OtraClave2027"), SIN, SIN);
        cuentas.aplicar(true, SIN, SIN, SIN);
        assertEquals(guardado, hash(ADMIN));
        assertEquals(200, login(ADMIN, NUEVA).statusCode());
    }

    @Test
    void dos_replicas_a_la_vez_dejan_una_sola_clave() throws Exception {
        var salida = new CountDownLatch(1);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var primera = pool.submit(() -> {
                salida.await();
                cuentas.aplicar(true, Optional.of("ReplicaUna1"), SIN, SIN);
                return null;
            });
            var segunda = pool.submit(() -> {
                salida.await();
                cuentas.aplicar(true, Optional.of("ReplicaDos2"), SIN, SIN);
                return null;
            });
            salida.countDown();
            primera.get();
            segunda.get();
        }
        int una = login(ADMIN, "ReplicaUna1").statusCode();
        int dos = login(ADMIN, "ReplicaDos2").statusCode();
        assertEquals(601, una + dos, "exactamente una réplica fija la clave: " + una + " / " + dos);
    }

    private void assertAviso(int indice, String email, String variable) {
        String aviso = avisos.get(indice);
        assertTrue(aviso.contains(email) && aviso.contains(variable), aviso);
        assertFalse(aviso.contains("$2a$") || aviso.contains("corta1") || aviso.contains(PUBLICA_DEMO), aviso);
    }

    private static Response login(String email, String clave) {
        return given().contentType(JSON)
                .body(new LoginRequest(email, clave, false))
                .post("/api/v1/auth/login");
    }

    private static Response refresh(String token) {
        return given().contentType(JSON).body(new RefreshRequest(token)).post("/api/v1/auth/refresh");
    }

    private String hash(String email) throws SQLException {
        try (Connection con = ds.getConnection();
                Statement st = con.createStatement();
                var rs = st.executeQuery("SELECT password_hash FROM usuario WHERE email = '" + email + "'")) {
            rs.next();
            return rs.getString(1);
        }
    }

    private void ejecutar(String sql) throws SQLException {
        try (Connection con = ds.getConnection();
                Statement st = con.createStatement()) {
            st.execute(sql);
        }
    }
}
