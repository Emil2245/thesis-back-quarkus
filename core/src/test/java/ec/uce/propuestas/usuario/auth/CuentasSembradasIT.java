package ec.uce.propuestas.usuario.auth;

import static io.restassured.RestAssured.given;
import static io.restassured.http.ContentType.JSON;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import ec.uce.propuestas.support.CuentasDePrueba;
import ec.uce.propuestas.usuario.auth.dto.LoginRequest;
import ec.uce.propuestas.usuario.auth.dto.RefreshRequest;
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

/** La clave pública se reemplaza; en producción, un administrador que la conserve queda desactivado (plan 059). */
@QuarkusTest
class CuentasSembradasIT {

    private static final String ADMIN = CuentasSembradas.ADMIN;
    private static final String JOHN = CuentasSembradas.JOHN;
    private static final String ANA = CuentasSembradas.ANA;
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

    /** Deja las tres cuentas como las crea el script (la tabla es compartida con otras clases). */
    @BeforeEach
    void sembrar() throws SQLException {
        restaurar();
        logger.addHandler(captura);
    }

    @AfterEach
    void limpiar() throws SQLException {
        logger.removeHandler(captura);
        configurar(false, SIN, SIN, SIN);
        restaurar();
    }

    private void restaurar() throws SQLException {
        ejecutar("TRUNCATE usuario CASCADE");
        CuentasDePrueba.crear(ds);
    }

    /** Lo que Core tendría con ese perfil y esas variables, sin reiniciarlo. */
    private void configurar(boolean prod, Optional<String> admin, Optional<String> john, Optional<String> ana) {
        CuentasSembradas bean = ClientProxy.unwrap(cuentas);
        bean.prod = prod;
        bean.claveAdmin = admin;
        bean.claveJohn = john;
        bean.claveAna = ana;
    }

    private void arrancar(boolean prod, Optional<String> admin, Optional<String> john, Optional<String> ana) {
        configurar(prod, admin, john, ana);
        cuentas.alArrancar(new StartupEvent());
    }

    @Test
    void el_script_crea_las_cuentas_con_los_hashes_publicos() throws Exception {
        assertEquals(CuentasSembradas.HASH_ADMIN, hash(ADMIN));
        assertEquals(CuentasSembradas.HASH_DEMO, hash(JOHN));
        assertEquals(CuentasSembradas.HASH_DEMO, hash(ANA));
        assertEquals("SUPER_ADMIN", login(ADMIN, "admin").path("usuario.rol"));
        assertEquals("USUARIO", login(JOHN, PUBLICA_DEMO).path("usuario.rol"));
        assertEquals("USUARIO", login(ANA, PUBLICA_DEMO).path("usuario.rol"));
    }

    @Test
    void repetir_el_script_no_cambia_una_cuenta_que_ya_existe() throws SQLException {
        ejecutar("UPDATE usuario SET password_hash = 'otro', nombre = 'Otra', activo = FALSE, email = 'Ana@gmail.com'"
                + " WHERE email = '" + ANA + "'");
        CuentasDePrueba.crear(ds);
        assertEquals("otro", hash("Ana@gmail.com"));
        assertEquals("", hash(ANA));
    }

    /** La clave de SEED_ADMIN_PASSWORD la cifra PostgreSQL en el script; Core tiene que reconocer ese hash. */
    @Test
    void el_script_admite_otra_clave_para_el_administrador() throws SQLException {
        ejecutar("DELETE FROM usuario WHERE email = '" + ADMIN + "'");
        CuentasDePrueba.crear(ds, "Ob'ra ñ 2026");

        arrancar(true, SIN, SIN, SIN);

        assertEquals(200, login(ADMIN, "Ob'ra ñ 2026").statusCode());
        assertEquals(401, login(ADMIN, "admin").statusCode());
        assertEquals(List.of(), avisos);
    }

    @Test
    void con_variable_reemplaza_la_clave_activa_la_cuenta_y_corta_sesiones_previas() throws SQLException {
        for (boolean prod : new boolean[] {true, false}) {
            configurar(false, SIN, SIN, SIN);
            restaurar();
            String refreshPrevio = login(ADMIN, "admin").path("refreshToken");
            ejecutar("UPDATE usuario SET activo = FALSE WHERE email = '" + ADMIN + "'");

            arrancar(prod, Optional.of(NUEVA), Optional.of(NUEVA), Optional.of(NUEVA));

            assertEquals(401, login(ADMIN, "admin").statusCode());
            assertEquals(200, login(ADMIN, NUEVA).statusCode());
            assertEquals(200, login(JOHN, NUEVA).statusCode());
            assertEquals(200, login(ANA, NUEVA).statusCode());
            assertEquals(401, refresh(refreshPrevio).statusCode());
        }
        assertEquals(List.of(), avisos);
    }

    @Test
    void sin_variable_en_prod_solo_se_desactiva_el_administrador() throws SQLException {
        String refresh = login(ADMIN, "admin").path("refreshToken");

        arrancar(true, SIN, SIN, SIN);

        Response rechazado = login(ADMIN, "admin");
        assertEquals(403, rechazado.statusCode());
        assertEquals("cuenta-desactivada", rechazado.path("codigo"));
        assertEquals(200, login(JOHN, PUBLICA_DEMO).statusCode());
        assertEquals(200, login(ANA, PUBLICA_DEMO).statusCode());
        assertEquals(401, refresh(refresh).statusCode());
        assertEquals(1, avisos.size(), avisos.toString());
        assertAviso(0, ADMIN, "SEED_ADMIN_PASSWORD");
    }

    /** El script se ejecuta con Core ya en marcha: la regla se aplica al primer intento de entrar. */
    @Test
    void cuentas_creadas_despues_de_arrancar_en_prod() throws SQLException {
        configurar(true, SIN, SIN, SIN);
        Response rechazado = login("Admin@UCE.edu.ec", "admin");
        assertEquals(403, rechazado.statusCode());
        assertEquals("cuenta-desactivada", rechazado.path("codigo"));
        assertEquals("f", leer("SELECT activo FROM usuario WHERE email = '" + ADMIN + "'"));
        assertEquals(200, login(JOHN, PUBLICA_DEMO).statusCode());
        assertEquals(200, login(ANA, PUBLICA_DEMO).statusCode());

        restaurar();
        configurar(true, Optional.of(NUEVA), SIN, SIN);
        assertEquals(401, login(ADMIN, "admin").statusCode());
        assertEquals(200, login(ADMIN, NUEVA).statusCode());
    }

    /** John pasa a administrador: su clave pública deja de valer, también para renovar la sesión que tenía. */
    @Test
    void un_usuario_de_prueba_ascendido_a_administrador_no_conserva_la_clave_publica_en_prod() throws SQLException {
        configurar(true, SIN, SIN, SIN);
        String refresh = login(JOHN, PUBLICA_DEMO).path("refreshToken");
        ejecutar("UPDATE usuario SET rol = 'SUPER_ADMIN' WHERE email = '" + JOHN + "'");
        assertEquals(401, refresh(refresh).statusCode());
        assertEquals(403, login(JOHN, PUBLICA_DEMO).statusCode());
        assertEquals(1, avisos.size(), avisos.toString());
        assertAviso(0, JOHN, "SEED_JOHN_PASSWORD");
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
        arrancar(false, SIN, SIN, SIN);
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

        arrancar(true, SIN, Optional.of(NUEVA), SIN);

        assertEquals(propio, hash(ADMIN));
        assertEquals(200, login(ADMIN, "ClavePropia1").statusCode());
        assertEquals(200, login(JOHN, "ClavePropia1").statusCode());
        assertEquals(401, login(JOHN, NUEVA).statusCode());
        assertEquals(List.of(), avisos);
    }

    @Test
    void clave_invalida_o_publica_desactiva_al_administrador_en_prod_y_en_lo_demas_solo_avisa() throws SQLException {
        arrancar(false, Optional.of("corta1"), Optional.of(PUBLICA_DEMO), SIN);
        assertEquals(200, login(ADMIN, "admin").statusCode());
        assertEquals(200, login(JOHN, PUBLICA_DEMO).statusCode());
        assertAviso(0, ADMIN, "SEED_ADMIN_PASSWORD");
        assertAviso(1, JOHN, "SEED_JOHN_PASSWORD");

        avisos.clear();
        arrancar(true, Optional.of(PUBLICA_DEMO), Optional.of(PUBLICA_DEMO), Optional.of(NUEVA));
        assertEquals(403, login(ADMIN, "admin").statusCode());
        assertEquals(200, login(JOHN, PUBLICA_DEMO).statusCode());
        assertEquals(200, login(ANA, NUEVA).statusCode());
        assertAviso(0, ADMIN, "SEED_ADMIN_PASSWORD");
        assertAviso(1, JOHN, "SEED_JOHN_PASSWORD");
    }

    @Test
    void arranque_repetido_conserva_la_clave_y_recupera_una_cuenta_desactivada() throws SQLException {
        arrancar(true, SIN, SIN, SIN);
        arrancar(true, SIN, SIN, SIN);
        assertEquals(403, login(ADMIN, "admin").statusCode());
        assertEquals(1, avisos.size(), avisos.toString());

        arrancar(true, Optional.of(NUEVA), SIN, SIN);
        String guardado = hash(ADMIN);
        assertNotEquals(CuentasSembradas.HASH_ADMIN, guardado);
        arrancar(true, Optional.of("OtraClave2027"), SIN, SIN);
        arrancar(true, SIN, SIN, SIN);
        assertEquals(guardado, hash(ADMIN));
        assertEquals(200, login(ADMIN, NUEVA).statusCode());
    }

    @Test
    void dos_replicas_a_la_vez_no_fallan_y_reemplazan_la_clave() throws Exception {
        configurar(true, Optional.of(NUEVA), SIN, SIN);
        var salida = new CountDownLatch(1);
        try (var pool = Executors.newFixedThreadPool(2)) {
            List<Future<Boolean>> replicas = new ArrayList<>();
            for (int i = 0; i < 2; i++) {
                replicas.add(pool.submit(() -> {
                    salida.await();
                    return cuentas.revisarAlEntrar(ADMIN);
                }));
            }
            salida.countDown();
            int cambios = 0;
            for (var replica : replicas) cambios += replica.get() ? 1 : 0;
            assertEquals(1, cambios, "exactamente una réplica fija la clave");
        }
        assertEquals(200, login(ADMIN, NUEVA).statusCode());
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
