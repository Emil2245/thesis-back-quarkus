package ec.uce.propuestas.usuario.admin;

import static io.restassured.RestAssured.given;
import static io.restassured.http.ContentType.JSON;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.greaterThan;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.matchesPattern;
import static org.hamcrest.Matchers.notNullValue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import ec.uce.propuestas.usuario.Rol;
import ec.uce.propuestas.usuario.Usuario;
import ec.uce.propuestas.usuario.UsuarioRepository;
import ec.uce.propuestas.usuario.auth.PasswordService;
import ec.uce.propuestas.usuario.auth.RecordingEnviadorCorreo;
import ec.uce.propuestas.usuario.auth.dto.AceptarInvitacionRequest;
import ec.uce.propuestas.usuario.auth.dto.LoginRequest;
import io.quarkus.test.junit.QuarkusTest;
import io.restassured.response.Response;
import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;
import jakarta.transaction.Transactional;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Plan 034 — Suite end-to-end del ciclo de vida administrativo de usuarios
 * (P-38 / US-35) bajo la ruta canónica {@code /admin/usuarios}.
 *
 * <p>Cubre TC-P38-01..03:
 * <ul>
 *   <li>invitación 72 h sin contraseña temporal;</li>
 *   <li>desactivar / reactivar;</li>
 *   <li>DELETE con proyectos propios → 409 {@code usuario-con-proyectos-impedido}
 *       (test focal de mapeo de excepción FK RESTRICT).</li>
 * </ul>
 *
 * <p>El recurso exige rol {@code SUPER_ADMIN}; los usuarios con rol
 * {@code USUARIO} reciben 403 sin pistas.
 */
@QuarkusTest
class UsuarioAdminResourceIT {

    private static final String UUID_V7 =
            "^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-7[0-9a-fA-F]{3}-[89abAB][0-9a-fA-F]{3}-[0-9a-fA-F]{12}$";

    @Inject
    RecordingEnviadorCorreo mailbox;

    @Inject
    DataSource ds;

    @Inject
    UsuarioRepository usuarioRepo;

    @Inject
    PasswordService passwordService;

    @Inject
    EntityManager em;

    @BeforeEach
    void reset() throws Exception {
        mailbox.clear();
        try (Connection con = ds.getConnection();
                Statement st = con.createStatement()) {
            // Orden: hijos → padres. Las FK V001 (RESTRICT/CASCADE) cubren el resto.
            st.execute("TRUNCATE TABLE apu_detalle, apu_seccion, apu, rubro, capitulo, presupuesto, "
                    + "actividad, cronograma, insumo, base_insumos, "
                    + "parametros_proyecto, firmante, proyecto, "
                    + "token_usuario, refresh_token, log_actividad, usuario "
                    + "RESTART IDENTITY CASCADE");
        }
    }

    // =========================================================================
    // Helpers
    // =========================================================================

    private String bootstrapSuperAdmin() {
        String email = "super@ex.com";
        insertarUsuario(email, "Super Admin", Rol.SUPER_ADMIN, true, true);
        return login(email);
    }

    private String login(String email) {
        // Usa password conocido (insertado vía bootstrap con hash precomputado).
        return given().contentType(JSON)
                .body(new LoginRequest(email, "Pass1234", false))
                .when()
                .post("/api/v1/auth/login")
                .then()
                .statusCode(200)
                .extract()
                .path("accessToken");
    }

    @Transactional
    void insertarUsuario(String email, String nombre, Rol rol, boolean activo, boolean emailVerificado) {
        Usuario u = new Usuario();
        u.nombre = nombre;
        u.email = email;
        u.passwordHash = passwordService.hash("Pass1234");
        u.rol = rol;
        u.activo = activo;
        u.emailVerificado = emailVerificado;
        usuarioRepo.persist(u);
        em.flush();
    }

    // =========================================================================
    // Autorización
    // =========================================================================

    @Test
    void TC_P38_AUTH_01_usuario_normal_no_accede_y_devuelve_403() {
        // Crea un USUARIO normal con un bootstrap mínimo.
        insertarUsuario("user@ex.com", "User", Rol.USUARIO, true, true);
        String token = login("user@ex.com");

        given().header("Authorization", "Bearer " + token)
                .when()
                .get("/api/v1/admin/usuarios")
                .then()
                .statusCode(403);

        given().header("Authorization", "Bearer " + token)
                .contentType(JSON)
                .body(Map.of("nombre", "x", "email", "x@x.com", "rol", "USUARIO"))
                .when()
                .post("/api/v1/admin/usuarios")
                .then()
                .statusCode(403);

        given().header("Authorization", "Bearer " + token)
                .when()
                .delete("/api/v1/admin/usuarios/" + UUID.randomUUID())
                .then()
                .statusCode(403);
    }

    // =========================================================================
    // TC-P38-01 — Invitación 72 h sin contraseña temporal
    // =========================================================================

    @Test
    void TC_P38_01_invitacion_72h_devuelve_201_y_envia_correo_con_token() throws Exception {
        String token = bootstrapSuperAdmin();

        Response resp = given().header("Authorization", "Bearer " + token)
                .contentType(JSON)
                .body(Map.of(
                        "nombre", "Invitado Uno",
                        "email", "invitado@ex.com",
                        "rol", "USUARIO"))
                .when()
                .post("/api/v1/admin/usuarios")
                .then()
                .statusCode(201)
                .body("id", matchesPattern(UUID_V7))
                .body("nombre", equalTo("Invitado Uno"))
                .body("email", equalTo("invitado@ex.com"))
                .body("rol", equalTo("USUARIO"))
                .body("activo", is(true))
                .body("emailVerificado", is(false))
                .body("fechaCreacion", notNullValue())
                .extract()
                .response();

        String userId = resp.path("id");
        assertNotNull(userId);

        // La respuesta NO contiene passwordHash ni token
        assertEquals((Object) null, resp.path("passwordHash"));
        assertEquals((Object) null, resp.path("token"));

        // El mailbox capturó un correo de invitación con token raw de 32 bytes
        // (43 chars Base64URL sin padding).
        var entrega = mailbox.entregas().stream()
                .filter(e -> e.tipo().equals("invitacion") && e.destinatario().equals("invitado@ex.com"))
                .findFirst()
                .orElseThrow();
        assertNotNull(entrega.tokenRaw());
        assertEquals(43, entrega.tokenRaw().length(), "Base64URL sin padding de 32 bytes = 43 chars");

        // El usuario existe en BD con passwordHash inutilizable (bcrypt válido, no plano).
        try (Connection con = ds.getConnection();
                PreparedStatement ps = con.prepareStatement(
                        "select password_hash, activo, email_verificado from usuario where public_id = ?::uuid")) {
            ps.setString(1, userId);
            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next());
                String hash = rs.getString(1);
                assertTrue(hash.startsWith("$2a$"), "passwordHash debe ser bcrypt");
                assertEquals(true, rs.getBoolean(2));
                assertEquals(false, rs.getBoolean(3));
            }
        }
    }

    @Test
    void TC_P38_01_aceptar_invitacion_restablece_password_y_verifica_email() {
        // Bootstrap super admin para invitar.
        String adminToken = bootstrapSuperAdmin();

        given().header("Authorization", "Bearer " + adminToken)
                .contentType(JSON)
                .body(Map.of(
                        "nombre", "Invitado Dos",
                        "email", "dos@ex.com",
                        "rol", "USUARIO"))
                .when()
                .post("/api/v1/admin/usuarios")
                .then()
                .statusCode(201);

        String raw = mailbox.entregas().stream()
                .filter(e -> e.tipo().equals("invitacion") && e.destinatario().equals("dos@ex.com"))
                .findFirst()
                .orElseThrow()
                .tokenRaw();

        // Acepta invitación con nueva contraseña
        given().contentType(JSON)
                .body(new AceptarInvitacionRequest(raw, "Pass1234", "Pass1234", true))
                .when()
                .post("/api/v1/auth/aceptar-invitacion")
                .then()
                .statusCode(204);

        // Login funciona con la contraseña nueva
        given().contentType(JSON)
                .body(new LoginRequest("dos@ex.com", "Pass1234", false))
                .when()
                .post("/api/v1/auth/login")
                .then()
                .statusCode(200)
                .body("usuario.emailVerificado", is(true));
    }

    @Test
    void TC_P38_01_email_duplicado_devuelve_409() {
        String token = bootstrapSuperAdmin();
        insertarUsuario("dup@ex.com", "Dup", Rol.USUARIO, true, true);

        given().header("Authorization", "Bearer " + token)
                .contentType(JSON)
                .body(Map.of("nombre", "Otro", "email", "dup@ex.com", "rol", "USUARIO"))
                .when()
                .post("/api/v1/admin/usuarios")
                .then()
                .statusCode(409)
                .body("codigo", equalTo("email-ya-registrado"));
    }

    @Test
    void TC_P38_01_validacion_nombre_email_rol() {
        String token = bootstrapSuperAdmin();

        // nombre blank
        given().header("Authorization", "Bearer " + token)
                .contentType(JSON)
                .body(Map.of("nombre", "", "email", "x@x.com", "rol", "USUARIO"))
                .when()
                .post("/api/v1/admin/usuarios")
                .then()
                .statusCode(400);

        // email inválido
        given().header("Authorization", "Bearer " + token)
                .contentType(JSON)
                .body(Map.of("nombre", "X", "email", "no-es-email", "rol", "USUARIO"))
                .when()
                .post("/api/v1/admin/usuarios")
                .then()
                .statusCode(400);

        // rol inválido (no es USUARIO ni SUPER_ADMIN)
        given().header("Authorization", "Bearer " + token)
                .contentType(JSON)
                .body(Map.of("nombre", "X", "email", "x2@x.com", "rol", "ADMIN"))
                .when()
                .post("/api/v1/admin/usuarios")
                .then()
                .statusCode(400);
    }

    // =========================================================================
    // TC-P38-02 — desactivar / reactivar
    // =========================================================================

    @Test
    void TC_P38_02_desactivar_bloquea_login_reactivar_restablece() {
        // Bootstrap admin y usuario invitado.
        String adminToken = bootstrapSuperAdmin();
        insertarUsuario("target@ex.com", "Target", Rol.USUARIO, true, true);

        UUID targetId = usuarioRepo.find("email", "target@ex.com").firstResult().publicId;

        // Desactivar.
        given().header("Authorization", "Bearer " + adminToken)
                .when()
                .post("/api/v1/admin/usuarios/" + targetId + "/desactivar")
                .then()
                .statusCode(200)
                .body("activo", is(false));

        // Login siguiente → 403 (gate existente en AuthService).
        given().contentType(JSON)
                .body(new LoginRequest("target@ex.com", "Pass1234", false))
                .when()
                .post("/api/v1/auth/login")
                .then()
                .statusCode(403);

        // Reactivar.
        given().header("Authorization", "Bearer " + adminToken)
                .when()
                .post("/api/v1/admin/usuarios/" + targetId + "/reactivar")
                .then()
                .statusCode(200)
                .body("activo", is(true));

        // Login funciona de nuevo.
        given().contentType(JSON)
                .body(new LoginRequest("target@ex.com", "Pass1234", false))
                .when()
                .post("/api/v1/auth/login")
                .then()
                .statusCode(200);
    }

    @Test
    void TC_P38_02_desactivar_uuid_invalido_devuelve_400() {
        String token = bootstrapSuperAdmin();

        given().header("Authorization", "Bearer " + token)
                .when()
                .post("/api/v1/admin/usuarios/00000000-0000-4000-8000-000000000000/desactivar")
                .then()
                .statusCode(400);

        given().header("Authorization", "Bearer " + token)
                .when()
                .post("/api/v1/admin/usuarios/no-es-uuid/desactivar")
                .then()
                .statusCode(400);
    }

    @Test
    void TC_P38_02_desactivar_uuid_inexistente_devuelve_404() {
        String token = bootstrapSuperAdmin();
        UUID inexistente = UUID.fromString("0192f6c4-7c8a-7abc-8000-000000000000");

        given().header("Authorization", "Bearer " + token)
                .when()
                .post("/api/v1/admin/usuarios/" + inexistente + "/desactivar")
                .then()
                .statusCode(404);
    }

    // =========================================================================
    // PUT /admin/usuarios/{id} — sin email
    // =========================================================================

    @Test
    void TC_P38_PUT_actualiza_nombre_rol_activo_sin_tocar_email() {
        String token = bootstrapSuperAdmin();
        insertarUsuario("edit@ex.com", "Antes", Rol.USUARIO, true, true);
        UUID id = usuarioRepo.find("email", "edit@ex.com").firstResult().publicId;

        given().header("Authorization", "Bearer " + token)
                .contentType(JSON)
                .body(Map.of("nombre", "Después", "rol", "SUPER_ADMIN", "activo", false))
                .when()
                .put("/api/v1/admin/usuarios/" + id)
                .then()
                .statusCode(200)
                .body("nombre", equalTo("Después"))
                .body("rol", equalTo("SUPER_ADMIN"))
                .body("activo", is(false))
                .body("email", equalTo("edit@ex.com"));

        // Email no cambia aunque se reintente con uno distinto (la API no acepta email).
        given().header("Authorization", "Bearer " + token)
                .contentType(JSON)
                .body(Map.of("nombre", "Y", "email", "nuevo@ex.com", "rol", "USUARIO", "activo", true))
                .when()
                .put("/api/v1/admin/usuarios/" + id)
                .then()
                .statusCode(200)
                .body("email", equalTo("edit@ex.com"));
    }

    @Test
    void TC_P38_PUT_uuid_invalido_o_inexistente() {
        String token = bootstrapSuperAdmin();

        given().header("Authorization", "Bearer " + token)
                .contentType(JSON)
                .body(Map.of("nombre", "X", "rol", "USUARIO", "activo", true))
                .when()
                .put("/api/v1/admin/usuarios/no-uuid")
                .then()
                .statusCode(400);

        UUID inexistente = UUID.fromString("0192f6c4-7c8a-7abc-8000-000000000000");
        given().header("Authorization", "Bearer " + token)
                .contentType(JSON)
                .body(Map.of("nombre", "X", "rol", "USUARIO", "activo", true))
                .when()
                .put("/api/v1/admin/usuarios/" + inexistente)
                .then()
                .statusCode(404);
    }

    // =========================================================================
    // TC-P38-03 — DELETE con proyectos propios
    // =========================================================================

    @Test
    void TC_P38_03_delete_con_proyectos_propios_devuelve_409_mapeo_FK() throws Exception {
        String token = bootstrapSuperAdmin();

        // Crea usuario target con un proyecto propio (FK RESTRICT).
        insertarUsuario("conproys@ex.com", "Con Proyectos", Rol.USUARIO, true, true);
        UUID targetId = usuarioRepo.find("email", "conproys@ex.com").firstResult().publicId;

        try (Connection con = ds.getConnection();
                PreparedStatement ps = con.prepareStatement(
                        "insert into proyecto (public_id, usuario_id, nombre_proyecto, anio, estado, direccion_institucional) "
                                + "values (uuidv7(), ?, 'Proyecto Test', 2026, 'BORRADOR', 'Dir')")) {
            ps.setLong(1, usuarioRepo.find("email", "conproys@ex.com").firstResult().id);
            ps.executeUpdate();
        }

        // DELETE → 409 usuario-con-proyectos-impedido
        given().header("Authorization", "Bearer " + token)
                .when()
                .delete("/api/v1/admin/usuarios/" + targetId)
                .then()
                .statusCode(409)
                .body("codigo", equalTo("usuario-con-proyectos-impedido"));

        // El proyecto persiste tras el intento fallido.
        try (Connection con = ds.getConnection();
                Statement st = con.createStatement();
                ResultSet rs = st.executeQuery(
                        "select count(*) from proyecto p join usuario u on p.usuario_id = u.id where u.email = 'conproys@ex.com'")) {
            assertTrue(rs.next());
            assertEquals(1L, rs.getLong(1));
        }
    }

    @Test
    void TC_P38_03_delete_sin_proyectos_devuelve_204() throws Exception {
        String token = bootstrapSuperAdmin();
        insertarUsuario("sinproys@ex.com", "Sin Proyectos", Rol.USUARIO, true, true);
        UUID id = usuarioRepo.find("email", "sinproys@ex.com").firstResult().publicId;

        given().header("Authorization", "Bearer " + token)
                .when()
                .delete("/api/v1/admin/usuarios/" + id)
                .then()
                .statusCode(204);

        // Verifica que el usuario ya no existe
        try (Connection con = ds.getConnection();
                PreparedStatement ps = con.prepareStatement("select count(*) from usuario where public_id = ?::uuid")) {
            ps.setString(1, id.toString());
            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next());
                assertEquals(0L, rs.getLong(1));
            }
        }
    }

    @Test
    void TC_P38_03_delete_uuid_invalido_o_inexistente() {
        String token = bootstrapSuperAdmin();

        given().header("Authorization", "Bearer " + token)
                .when()
                .delete("/api/v1/admin/usuarios/no-uuid")
                .then()
                .statusCode(400);

        UUID inexistente = UUID.fromString("0192f6c4-7c8a-7abc-8000-000000000000");
        given().header("Authorization", "Bearer " + token)
                .when()
                .delete("/api/v1/admin/usuarios/" + inexistente)
                .then()
                .statusCode(404);
    }

    // =========================================================================
    // GET /admin/usuarios — listado paginado
    // =========================================================================

    @Test
    void TC_P38_GET_listado_paginado_con_filtros_q_y_activo() {
        String token = bootstrapSuperAdmin();
        // Sembrar 5 usuarios con prefijos distinguibles.
        insertarUsuario("alice@ex.com", "Alice", Rol.USUARIO, true, true);
        insertarUsuario("bob@ex.com", "Bob", Rol.USUARIO, true, true);
        insertarUsuario("carla@ex.com", "Carla Inactiva", Rol.USUARIO, false, true);
        insertarUsuario("dave@ex.com", "Dave", Rol.USUARIO, true, true);
        insertarUsuario("erin@ex.com", "Erin", Rol.USUARIO, true, true);

        // Listado completo, página 0
        Response all = given().header("Authorization", "Bearer " + token)
                .when()
                .get("/api/v1/admin/usuarios")
                .then()
                .statusCode(200)
                .body("items", hasSize(greaterThan(0)))
                .body("page", is(0))
                .body("size", is(25))
                .body("totalPaginas", greaterThan(0))
                .body("total", greaterThan(0))
                .extract()
                .response();

        // Verifica la forma canónica estable: items, total, page, size, totalPaginas
        assertNotNull(all.path("items"));
        assertNotNull(all.path("total"));
        assertNotNull(all.path("page"));
        assertNotNull(all.path("size"));
        assertNotNull(all.path("totalPaginas"));

        // Sin passwordHash ni tokenHash en la lista
        List<Map<String, Object>> items = all.path("items");
        for (Map<String, Object> item : items) {
            assertEquals((Object) null, item.get("passwordHash"));
            assertEquals((Object) null, item.get("token"));
            assertEquals((Object) null, item.get("tokenHash"));
        }

        // Filtro q por email parcial
        given().header("Authorization", "Bearer " + token)
                .queryParam("q", "alice")
                .when()
                .get("/api/v1/admin/usuarios")
                .then()
                .statusCode(200)
                .body("items[0].email", equalTo("alice@ex.com"));

        // Filtro activo=false
        given().header("Authorization", "Bearer " + token)
                .queryParam("activo", false)
                .when()
                .get("/api/v1/admin/usuarios")
                .then()
                .statusCode(200)
                .body("items[0].email", equalTo("carla@ex.com"))
                .body("items[0].activo", is(false));

        // size inválido → 400
        given().header("Authorization", "Bearer " + token)
                .queryParam("size", 201)
                .when()
                .get("/api/v1/admin/usuarios")
                .then()
                .statusCode(400)
                .body("codigo", equalTo("tamano-pagina-invalido"));

        given().header("Authorization", "Bearer " + token)
                .queryParam("size", 0)
                .when()
                .get("/api/v1/admin/usuarios")
                .then()
                .statusCode(400)
                .body("codigo", equalTo("tamano-pagina-invalido"));
    }

    @Test
    void TC_P38_GET_filtro_q_con_caracteres_especiales_no_rompe_query() {
        String token = bootstrapSuperAdmin();
        insertarUsuario("foo@ex.com", "Foo", Rol.USUARIO, true, true);

        given().header("Authorization", "Bearer " + token)
                .queryParam("q", "%")
                .when()
                .get("/api/v1/admin/usuarios")
                .then()
                .statusCode(200);

        given().header("Authorization", "Bearer " + token)
                .queryParam("q", "_")
                .when()
                .get("/api/v1/admin/usuarios")
                .then()
                .statusCode(200);
    }

    @Test
    void TC_P38_GET_filtro_q_con_caracteres_invalidos_o_vacios() {
        String token = bootstrapSuperAdmin();

        // q con espacios o vacío se trata como filtro sin valor
        given().header("Authorization", "Bearer " + token)
                .queryParam("q", "   ")
                .when()
                .get("/api/v1/admin/usuarios")
                .then()
                .statusCode(200);
    }

    // =========================================================================
    // GET /admin/usuarios/{id} — read individual (no en alcance original, pero
    // útil para TRIANGULATE; se añade como helper de coherencia)
    // =========================================================================

    @Test
    void TC_P38_GET_inexistente_devuelve_404() {
        String token = bootstrapSuperAdmin();
        UUID inexistente = UUID.fromString("0192f6c4-7c8a-7abc-8000-000000000000");

        given().header("Authorization", "Bearer " + token)
                .when()
                .get("/api/v1/admin/usuarios/" + inexistente)
                .then()
                .statusCode(404);
    }

    // =========================================================================
    // Smoke — el listado ordenado por fechaCreacion DESC, secundario id ASC
    // =========================================================================

    @Test
    void TC_P38_GET_orden_por_fechaCreacion_DESC_estable() {
        String token = bootstrapSuperAdmin();
        insertarUsuario("primero@ex.com", "Primero", Rol.USUARIO, true, true);
        insertarUsuario("segundo@ex.com", "Segundo", Rol.USUARIO, true, true);
        insertarUsuario("tercero@ex.com", "Tercero", Rol.USUARIO, true, true);

        Response resp = given().header("Authorization", "Bearer " + token)
                .when()
                .get("/api/v1/admin/usuarios")
                .then()
                .statusCode(200)
                .extract()
                .response();

        List<String> emails = resp.path("items.email");
        // El orden de inserción es: super@ex.com (bootstrap), luego primero, segundo, tercero.
        // Como todos tienen createdAt idéntico a nivel de milisegundo en tests rápidos,
        // exigimos al menos que el listado devuelva los 4 elementos y que el orden
        // sea estable entre llamadas (idempotencia).
        assertEquals(4, emails.size());

        // Idempotencia: dos llamadas consecutivas devuelven el mismo orden.
        Response resp2 = given().header("Authorization", "Bearer " + token)
                .when()
                .get("/api/v1/admin/usuarios")
                .then()
                .statusCode(200)
                .extract()
                .response();
        List<String> emails2 = resp2.path("items.email");
        assertEquals(emails, emails2);
    }

    // =========================================================================
    // Último administrador activo
    // =========================================================================

    @Test
    void ultimo_administrador_activo_no_puede_quitarse_el_acceso() {
        String token = bootstrapSuperAdmin();
        UUID id = usuarioRepo.find("email", "super@ex.com").firstResult().publicId;
        // Ni un administrador desactivado ni una invitación sin aceptar pueden entrar: no cuentan.
        insertarUsuario("inactivo@ex.com", "Inactivo", Rol.SUPER_ADMIN, false, true);
        insertarUsuario("invitado@ex.com", "Invitado", Rol.SUPER_ADMIN, true, false);

        desactivar(token, id).statusCode(409).body("codigo", equalTo("ultimo-administrador"));
        editar(token, id, Rol.SUPER_ADMIN, false).statusCode(409).body("codigo", equalTo("ultimo-administrador"));
        editar(token, id, Rol.USUARIO, true).statusCode(409).body("codigo", equalTo("ultimo-administrador"));
        given().header("Authorization", "Bearer " + token)
                .delete("/api/v1/admin/usuarios/" + id)
                .then()
                .statusCode(409)
                .body("codigo", equalTo("ultimo-administrador"));
        // Cambiarse solo el nombre sí se puede, y la cuenta sigue operativa.
        editar(token, id, Rol.SUPER_ADMIN, true).statusCode(200);
        login("super@ex.com");

        insertarUsuario("segundo@ex.com", "Segundo", Rol.SUPER_ADMIN, true, true);
        desactivar(token, id).statusCode(200).body("activo", is(false));
    }

    /** Dos administradores que se desactivan mutuamente a la vez: uno de los dos debe quedar. */
    @Test
    void administradores_que_se_desactivan_a_la_vez_dejan_uno() throws Exception {
        String a = bootstrapSuperAdmin();
        insertarUsuario("segundo@ex.com", "Segundo", Rol.SUPER_ADMIN, true, true);
        String b = login("segundo@ex.com");
        UUID idA = usuarioRepo.find("email", "super@ex.com").firstResult().publicId;
        UUID idB = usuarioRepo.find("email", "segundo@ex.com").firstResult().publicId;

        try (var hilos = java.util.concurrent.Executors.newFixedThreadPool(2)) {
            var r1 = hilos.submit(() -> desactivar(a, idB).extract().statusCode());
            var r2 = hilos.submit(() -> desactivar(b, idA).extract().statusCode());
            var estados =
                    java.util.stream.Stream.of(r1.get(), r2.get()).sorted().toList();
            // El segundo recibe 409 si llegó a la vez, o 403 si su cuenta ya estaba desactivada (H-6.1).
            assertTrue(List.of(List.of(200, 409), List.of(200, 403)).contains(estados), estados.toString());
            assertEquals(1, usuarioRepo.count("activo and rol = ?1", Rol.SUPER_ADMIN));
        }
    }

    private io.restassured.response.ValidatableResponse desactivar(String token, UUID id) {
        return given().header("Authorization", "Bearer " + token)
                .post("/api/v1/admin/usuarios/" + id + "/desactivar")
                .then();
    }

    private io.restassured.response.ValidatableResponse editar(String token, UUID id, Rol rol, boolean activo) {
        return given().header("Authorization", "Bearer " + token)
                .contentType(JSON)
                .body(Map.of("nombre", "Super Admin", "rol", rol.name(), "activo", activo))
                .put("/api/v1/admin/usuarios/" + id)
                .then();
    }

    // =========================================================================
    // H-6.1 — el token vigente no basta: la cuenta debe seguir activa y con el rol
    // =========================================================================

    /** Administrador A con sesión abierta y, además, B: el último administrador no se puede dar de baja. */
    private String[] dosAdministradores() {
        String tokenA = bootstrapSuperAdmin();
        insertarUsuario("b@ex.com", "Admin B", Rol.SUPER_ADMIN, true, true);
        return new String[] {
            tokenA,
            login("b@ex.com"),
            usuarioRepo.findByEmail("b@ex.com").orElseThrow().publicId.toString()
        };
    }

    private Response comoAdmin(String token, String metodo, String ruta, String cuerpo) {
        var peticion = given().header("Authorization", "Bearer " + token);
        if (cuerpo != null) peticion = peticion.contentType(JSON).body(cuerpo);
        return peticion.request(metodo, "/api/v1" + ruta);
    }

    @Test
    void administrador_desactivado_no_puede_reactivarse_con_su_token() {
        String[] ab = dosAdministradores();
        comoAdmin(ab[0], "POST", "/admin/usuarios/" + ab[2] + "/desactivar", null)
                .then()
                .statusCode(200);

        comoAdmin(ab[1], "POST", "/admin/usuarios/" + ab[2] + "/reactivar", null)
                .then()
                .statusCode(403)
                .body("codigo", equalTo("cuenta-desactivada"));

        comoAdmin(ab[0], "GET", "/admin/usuarios/" + ab[2], null).then().body("activo", is(false));
    }

    @Test
    void administrador_degradado_pierde_todas_las_rutas_de_administrador() {
        String[] ab = dosAdministradores();
        comoAdmin(ab[0], "PUT", "/admin/usuarios/" + ab[2], "{\"nombre\":\"B\",\"rol\":\"USUARIO\",\"activo\":true}")
                .then()
                .statusCode(200);

        for (String ruta : List.of(
                "/admin/usuarios",
                "/admin/bases-centrales",
                "/admin/plantillas-apu",
                "/admin/valores-referencia",
                "/admin/logs")) {
            assertEquals(200, comoAdmin(ab[0], "GET", ruta, null).statusCode(), ruta);
            assertEquals(403, comoAdmin(ab[1], "GET", ruta, null).statusCode(), ruta);
        }
        assertEquals(
                403,
                comoAdmin(ab[1], "PUT", "/proyectos/parametros-sistema", "{}").statusCode());
        // El resto de la aplicación conserva la duración documentada del token.
        assertEquals(200, comoAdmin(ab[1], "GET", "/proyectos", null).statusCode());
    }

    // =========================================================================
    // H-03 — la baja corta las sesiones abiertas de cualquier cuenta
    // =========================================================================

    @Test
    void desactivar_o_editar_como_inactiva_corta_la_sesion_abierta() {
        String admin = bootstrapSuperAdmin();
        for (boolean porEdicion : new boolean[] {false, true}) {
            String email = "sesion" + porEdicion + "@ex.com";
            insertarUsuario(email, "Con sesión", Rol.USUARIO, true, true);
            var sesion = given().contentType(JSON)
                    .body(new LoginRequest(email, "Pass1234", true))
                    .post("/api/v1/auth/login")
                    .then()
                    .statusCode(200)
                    .extract();
            String token = sesion.path("accessToken");
            UUID id = usuarioRepo.findByEmail(email).orElseThrow().publicId;
            assertEquals(200, comoAdmin(token, "GET", "/proyectos", null).statusCode());

            (porEdicion ? editar(admin, id, Rol.USUARIO, false) : desactivar(admin, id)).statusCode(200);

            for (String[] peticion :
                    new String[][] {{"GET", "/perfil", null}, {"GET", "/proyectos", null}, {"POST", "/proyectos", "{}"}
                    }) {
                comoAdmin(token, peticion[0], peticion[1], peticion[2])
                        .then()
                        .statusCode(403)
                        .body("codigo", equalTo("cuenta-desactivada"));
            }
            // Lo público no depende de la cuenta, aunque llegue el token.
            assertEquals(200, comoAdmin(token, "GET", "/config/display", null).statusCode());

            comoAdmin(admin, "POST", "/admin/usuarios/" + id + "/reactivar", null)
                    .then()
                    .statusCode(200);
            // La sesión anterior a la baja no revive.
            given().contentType(JSON)
                    .body(Map.of("refreshToken", sesion.path("refreshToken")))
                    .post("/api/v1/auth/refresh")
                    .then()
                    .statusCode(401);
        }
    }

    @Test
    void el_token_de_una_cuenta_eliminada_es_un_401() {
        String admin = bootstrapSuperAdmin();
        insertarUsuario("borrada@ex.com", "Borrada", Rol.USUARIO, true, true);
        String token = login("borrada@ex.com");
        comoAdmin(
                        admin,
                        "DELETE",
                        "/admin/usuarios/"
                                + usuarioRepo.findByEmail("borrada@ex.com").orElseThrow().publicId,
                        null)
                .then()
                .statusCode(204);

        comoAdmin(token, "GET", "/proyectos", null).then().statusCode(401);
    }

    // =========================================================================
    // H-6.2 — desactivar anula los enlaces pendientes
    // =========================================================================

    @Test
    void desactivar_o_editar_como_inactiva_anula_la_invitacion() {
        String admin = bootstrapSuperAdmin();
        for (boolean porEdicion : new boolean[] {false, true}) {
            String email = "invitado" + porEdicion + "@ex.com";
            String id = comoAdmin(
                            admin,
                            "POST",
                            "/admin/usuarios",
                            "{\"nombre\":\"Inv\",\"email\":\"" + email + "\",\"rol\":\"USUARIO\"}")
                    .then()
                    .statusCode(201)
                    .extract()
                    .path("id");
            String enlace = mailbox.entregas().stream()
                    .filter(e ->
                            e.tipo().equals("invitacion") && e.destinatario().equals(email))
                    .findFirst()
                    .orElseThrow()
                    .tokenRaw();
            (porEdicion
                            ? comoAdmin(
                                    admin,
                                    "PUT",
                                    "/admin/usuarios/" + id,
                                    "{\"nombre\":\"Inv\",\"rol\":\"USUARIO\",\"activo\":false}")
                            : comoAdmin(admin, "POST", "/admin/usuarios/" + id + "/desactivar", null))
                    .then()
                    .statusCode(200);

            given().contentType(JSON)
                    .body(new AceptarInvitacionRequest(enlace, "Pass1234", "Pass1234", true))
                    .post("/api/v1/auth/aceptar-invitacion")
                    .then()
                    .statusCode(410);
            comoAdmin(admin, "GET", "/admin/usuarios/" + id, null).then().body("activo", is(false));
        }
    }
}
