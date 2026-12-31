package ec.uce.propuestas.schema;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Types;
import java.util.Set;
import java.util.UUID;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Restricciones de las tablas del cronograma (plan 027) e identificadores públicos de lo que enlaza. */
@QuarkusTest
class CronogramaSchemaIT {

    private static final String UUIDV7_REGEX =
            "^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-7[0-9a-fA-F]{3}-[89abAB][0-9a-fA-F]{3}-[0-9a-fA-F]{12}$";

    @Inject
    DataSource dataSource;

    @BeforeEach
    void reset() throws Exception {
        try (Connection connection = dataSource.getConnection();
                Statement statement = connection.createStatement()) {
            statement.execute("TRUNCATE TABLE cronograma, actividad, apu_detalle, apu_seccion, apu, "
                    + "rubro, capitulo, presupuesto, insumo, base_insumos, parametros_proyecto, "
                    + "firmante, proyecto, token_usuario, refresh_token, usuario RESTART IDENTITY CASCADE");
        }
    }

    @Test
    void cronograma_and_actividad_public_id_is_uuid_not_null_unique_with_uuidv7_default() throws Exception {
        for (String table : new String[] {"cronograma", "actividad"}) {
            Column publicId = column(table, "public_id");
            assertNotNull(publicId, table + " must declare public_id");
            assertEquals("uuid", publicId.type());
            assertEquals("NO", publicId.nullability());
            assertNotNull(publicId.defaultExpression());
            assertTrue(publicId.defaultExpression().contains("uuidv7()"));
            assertTrue(hasUniqueConstraint(table, "public_id"));
        }
    }

    @Test
    void cronograma_and_actividad_have_shared_immutability_trigger() throws Exception {
        for (String table : new String[] {"cronograma", "actividad"}) {
            assertTrue(tableHasTriggerNamed(table, "trg_public_id_immutable"));
        }
        assertTrue(sharedImmutabilityFunctionExists());
    }

    @Test
    void fresh_rows_receive_unique_uuidv7_public_ids() throws Exception {
        Fixture fixture = seedFixture();
        long cronogramaId = insertCronograma(fixture.presupuestoId(), "SEMANA", 12, null);
        long actividadId = insertActividad(cronogramaId, fixture.rubroId());

        UUID cronogramaPublicId = queryUuid("SELECT public_id FROM cronograma WHERE id = ?", cronogramaId);
        UUID actividadPublicId = queryUuid("SELECT public_id FROM actividad WHERE id = ?", actividadId);
        UUID rubroPublicId = queryUuid("SELECT public_id FROM rubro WHERE id = ?", fixture.rubroId());
        UUID capituloPublicId = queryUuid("SELECT public_id FROM capitulo WHERE id = ?", capituloDe(fixture));
        var ids = Set.of(cronogramaPublicId, actividadPublicId, rubroPublicId, capituloPublicId);
        assertEquals(4, ids.size());
        for (UUID id : ids) assertTrue(id.toString().matches(UUIDV7_REGEX), id.toString());
    }

    @Test
    void direct_public_id_updates_are_rejected_and_original_values_remain() throws Exception {
        Fixture fixture = seedFixture();
        long cronogramaId = insertCronograma(fixture.presupuestoId(), "SEMANA", 12, null);
        long actividadId = insertActividad(cronogramaId, fixture.rubroId());

        assertPublicIdUpdateRejected("cronograma", cronogramaId);
        assertPublicIdUpdateRejected("actividad", actividadId);
        assertPublicIdUpdateRejected("rubro", fixture.rubroId());
        assertPublicIdUpdateRejected("capitulo", capituloDe(fixture));
    }

    private long capituloDe(Fixture fixture) throws Exception {
        return queryLong("SELECT capitulo_id FROM rubro WHERE id = " + fixture.rubroId());
    }

    @Test
    void cronograma_fingerprint_column_is_char_64_nullable() throws Exception {
        Column fingerprint = column("cronograma", "presupuesto_fingerprint_revisado");
        assertNotNull(fingerprint);
        assertTrue(fingerprint.type().equals("bpchar") || fingerprint.type().equals("character"));
        assertEquals("YES", fingerprint.nullability());
        assertEquals(
                64,
                queryLong("SELECT character_maximum_length FROM information_schema.columns "
                        + "WHERE table_schema=current_schema() AND table_name='cronograma' "
                        + "AND column_name='presupuesto_fingerprint_revisado'"));
    }

    @Test
    void cronograma_fingerprint_check_accepts_canonical_and_null_and_rejects_invalid_forms() throws Exception {
        String valid = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef";
        long validId = insertCronograma(seedFixture().presupuestoId(), "SEMANA", 12, valid);
        long nullId = insertCronograma(seedFixture().presupuestoId(), "SEMANA", 12, null);
        assertEquals(
                valid,
                queryString("SELECT btrim(presupuesto_fingerprint_revisado) FROM cronograma WHERE id = ?", validId));
        assertEquals(null, queryString("SELECT presupuesto_fingerprint_revisado FROM cronograma WHERE id = ?", nullId));

        assertFingerprintRejected(
                seedFixture().presupuestoId(), "0123456789ABCDEF0123456789ABCDEF0123456789ABCDEF0123456789ABCDEF");
        assertFingerprintRejected(
                seedFixture().presupuestoId(), "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcde");
        assertFingerprintRejected(seedFixture().presupuestoId(), "g".repeat(64));
    }

    @Test
    void cronograma_period_check_enforces_unit_dependent_boundaries() throws Exception {
        insertCronograma(seedFixture().presupuestoId(), "SEMANA", 1, null);
        insertCronograma(seedFixture().presupuestoId(), "SEMANA", 520, null);
        insertCronograma(seedFixture().presupuestoId(), "MES", 1, null);
        insertCronograma(seedFixture().presupuestoId(), "MES", 120, null);

        assertPeriodRejected(seedFixture().presupuestoId(), "SEMANA", 0);
        assertPeriodRejected(seedFixture().presupuestoId(), "SEMANA", 521);
        assertPeriodRejected(seedFixture().presupuestoId(), "MES", 0);
        assertPeriodRejected(seedFixture().presupuestoId(), "MES", 121);
    }

    @Test
    void duplicate_cronograma_for_same_presupuesto_is_rejected() throws Exception {
        Fixture fixture = seedFixture();
        insertCronograma(fixture.presupuestoId(), "SEMANA", 12, null);
        assertThrows(SQLException.class, () -> insertCronograma(fixture.presupuestoId(), "MES", 6, null));
        assertEquals(1, queryLong("SELECT count(*) FROM cronograma WHERE presupuesto_id = " + fixture.presupuestoId()));
    }

    @Test
    void duplicate_actividad_for_same_rubro_is_rejected() throws Exception {
        Fixture fixture = seedFixture();
        long cronogramaId = insertCronograma(fixture.presupuestoId(), "SEMANA", 12, null);
        insertActividad(cronogramaId, fixture.rubroId());
        assertThrows(SQLException.class, () -> insertActividad(cronogramaId, fixture.rubroId()));
        assertEquals(1, queryLong("SELECT count(*) FROM actividad WHERE rubro_id = " + fixture.rubroId()));
    }

    @Test
    void actividad_rejects_invalid_cronograma_and_rubro_foreign_keys() throws Exception {
        Fixture invalidCronogramaFixture = seedFixture();
        assertThrows(SQLException.class, () -> insertActividad(Long.MAX_VALUE, invalidCronogramaFixture.rubroId()));
        assertEquals(0, queryLong("SELECT count(*) FROM actividad"));

        Fixture invalidRubroFixture = seedFixture();
        long cronogramaId = insertCronograma(invalidRubroFixture.presupuestoId(), "SEMANA", 12, null);
        assertThrows(SQLException.class, () -> insertActividad(cronogramaId, Long.MAX_VALUE));
        assertEquals(0, queryLong("SELECT count(*) FROM actividad"));
    }

    @Test
    void cronograma_and_actividad_retain_bigint_identity_and_one_to_one_uniqueness() throws Exception {
        for (String table : new String[] {"cronograma", "actividad"}) {
            Column id = column(table, "id");
            assertNotNull(id);
            assertEquals("bigint", id.type());
            assertEquals("YES", id.identity());
        }
        assertTrue(hasUniqueConstraint("cronograma", "presupuesto_id"));
        assertTrue(hasUniqueConstraint("actividad", "rubro_id"));
    }

    @Test
    void cronograma_actividad_inert_seam_remains_intact() throws Exception {
        Column id = column("cronograma_actividad", "id");
        assertNotNull(id);
        assertEquals("bigint", id.type());
        assertEquals("YES", id.identity());
        assertTrue(hasUniqueConstraint("cronograma_actividad", "presupuesto_id"));
    }

    private void assertPublicIdUpdateRejected(String table, long id) throws Exception {
        UUID original = queryUuid("SELECT public_id FROM " + table + " WHERE id = ?", id);
        UUID replacement = UUID.fromString("0192f6c4-7c8a-7abc-8def-feedfacedead");
        assertNotEquals(original, replacement);
        try (Connection connection = dataSource.getConnection();
                PreparedStatement statement =
                        connection.prepareStatement("UPDATE " + table + " SET public_id = ? WHERE id = ?")) {
            statement.setObject(1, replacement);
            statement.setLong(2, id);
            assertThrows(SQLException.class, statement::executeUpdate, table + " direct public_id update must fail");
        }
        assertEquals(original, queryUuid("SELECT public_id FROM " + table + " WHERE id = ?", id));
    }

    private void assertPeriodRejected(long presupuestoId, String unidad, int numeroPeriodos) {
        assertThrows(SQLException.class, () -> insertCronograma(presupuestoId, unidad, numeroPeriodos, null));
    }

    private void assertFingerprintRejected(long presupuestoId, String fingerprint) {
        assertThrows(SQLException.class, () -> insertCronograma(presupuestoId, "SEMANA", 12, fingerprint));
    }

    private long insertCronograma(long presupuestoId, String unidad, int numeroPeriodos, String fingerprint)
            throws SQLException {
        try (Connection connection = dataSource.getConnection();
                PreparedStatement statement = connection.prepareStatement(
                        "INSERT INTO cronograma (presupuesto_id, unidad_tiempo, numero_periodos, "
                                + "presupuesto_fingerprint_revisado) VALUES (?, ?, ?, ?::char(64)) RETURNING id")) {
            statement.setLong(1, presupuestoId);
            statement.setString(2, unidad);
            statement.setInt(3, numeroPeriodos);
            if (fingerprint == null) {
                statement.setNull(4, Types.CHAR);
            } else {
                statement.setString(4, fingerprint);
            }
            try (ResultSet rows = statement.executeQuery()) {
                rows.next();
                return rows.getLong(1);
            }
        }
    }

    private long insertActividad(long cronogramaId, long rubroId) throws SQLException {
        try (Connection connection = dataSource.getConnection();
                PreparedStatement statement = connection.prepareStatement(
                        "INSERT INTO actividad (cronograma_id, rubro_id, peso_ponderado, avance_por_periodo) "
                                + "VALUES (?, ?, 0.5000, '{\"1\":\"0.5000\"}'::jsonb) RETURNING id")) {
            statement.setLong(1, cronogramaId);
            statement.setLong(2, rubroId);
            try (ResultSet rows = statement.executeQuery()) {
                rows.next();
                return rows.getLong(1);
            }
        }
    }

    private Fixture seedFixture() throws Exception {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        try (Connection connection = dataSource.getConnection()) {
            long ownerId = insertReturningId(
                    connection,
                    "INSERT INTO usuario (nombre, email, password_hash, rol, email_verificado, activo) "
                            + "VALUES ('Prueba Fixture', ?, 'placeholder-hash', 'USUARIO', TRUE, TRUE) RETURNING id",
                    "cronograma-" + suffix + "@ex.com");
            long proyectoId = insertReturningId(
                    connection,
                    "INSERT INTO proyecto (usuario_id, nombre_proyecto, codigo, descripcion, anio, estado, "
                            + "direccion_institucional) VALUES (?, 'Prueba FIXTURE', ?, '', 2026, 'BORRADOR', "
                            + "'GAD Fixture') RETURNING id",
                    ownerId,
                    "P-CRO-" + suffix);
            long presupuestoId = insertReturningId(
                    connection,
                    "INSERT INTO presupuesto (proyecto_id, version, es_vigente, total) "
                            + "VALUES (?, 1, FALSE, 0) RETURNING id",
                    proyectoId);
            long apuId = insertReturningId(
                    connection,
                    "INSERT INTO apu (presupuesto_id, codigo, descripcion, unidad, costo_directo, costo_indirecto, "
                            + "costo_total) VALUES (?, ?, 'Prueba APU', 'u', 0, 0, 0) RETURNING id",
                    presupuestoId,
                    "APU-" + suffix);
            long capituloId = insertReturningId(
                    connection,
                    "INSERT INTO capitulo (presupuesto_id, item, descripcion, orden, total) "
                            + "VALUES (?, ?, 'Prueba Capitulo', 1, 0) RETURNING id",
                    presupuestoId,
                    "CAP-" + suffix);
            long rubroId = insertReturningId(
                    connection,
                    "INSERT INTO rubro (capitulo_id, apu_id, item, codigo, descripcion, unidad, cantidad, "
                            + "precio_unitario, precio_total) VALUES (?, ?, ?, ?, 'Prueba Rubro', 'u', 1, 0, 0) "
                            + "RETURNING id",
                    capituloId,
                    apuId,
                    "R-" + suffix,
                    "R-" + suffix);
            return new Fixture(presupuestoId, rubroId);
        }
    }

    private long insertReturningId(Connection connection, String sql, Object... values) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            for (int i = 0; i < values.length; i++) {
                statement.setObject(i + 1, values[i]);
            }
            try (ResultSet rows = statement.executeQuery()) {
                rows.next();
                return rows.getLong(1);
            }
        }
    }

    private UUID queryUuid(String sql, long id) throws Exception {
        try (Connection connection = dataSource.getConnection();
                PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setLong(1, id);
            try (ResultSet rows = statement.executeQuery()) {
                assertTrue(rows.next());
                return rows.getObject(1, UUID.class);
            }
        }
    }

    private String queryString(String sql, long id) throws Exception {
        try (Connection connection = dataSource.getConnection();
                PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setLong(1, id);
            try (ResultSet rows = statement.executeQuery()) {
                assertTrue(rows.next());
                return rows.getString(1);
            }
        }
    }

    private boolean tableHasTriggerNamed(String table, String trigger) throws Exception {
        try (Connection connection = dataSource.getConnection();
                PreparedStatement statement = connection.prepareStatement("SELECT 1 FROM information_schema.triggers "
                        + "WHERE trigger_schema=current_schema() AND event_object_table=? AND trigger_name=?")) {
            statement.setString(1, table);
            statement.setString(2, trigger);
            try (ResultSet rows = statement.executeQuery()) {
                return rows.next();
            }
        }
    }

    private boolean sharedImmutabilityFunctionExists() throws Exception {
        return queryLong("SELECT count(*) FROM pg_proc WHERE proname='fn_assert_public_id_immutable' "
                        + "AND prorettype='trigger'::regtype")
                > 0;
    }

    private boolean hasUniqueConstraint(String table, String column) throws Exception {
        try (Connection connection = dataSource.getConnection();
                PreparedStatement statement =
                        connection.prepareStatement("SELECT 1 FROM information_schema.table_constraints tc "
                                + "JOIN information_schema.key_column_usage kcu ON tc.constraint_name=kcu.constraint_name "
                                + "AND tc.table_schema=kcu.table_schema WHERE tc.table_schema=current_schema() "
                                + "AND tc.table_name=? AND tc.constraint_type='UNIQUE' AND kcu.column_name=?")) {
            statement.setString(1, table);
            statement.setString(2, column);
            try (ResultSet rows = statement.executeQuery()) {
                return rows.next();
            }
        }
    }

    private Column column(String table, String name) throws Exception {
        try (Connection connection = dataSource.getConnection();
                PreparedStatement statement = connection.prepareStatement(
                        "SELECT data_type,is_nullable,column_default,is_identity FROM information_schema.columns "
                                + "WHERE table_schema=current_schema() AND table_name=? AND column_name=?")) {
            statement.setString(1, table);
            statement.setString(2, name);
            try (ResultSet row = statement.executeQuery()) {
                return row.next()
                        ? new Column(row.getString(1), row.getString(2), row.getString(3), row.getString(4))
                        : null;
            }
        }
    }

    private long queryLong(String sql) throws Exception {
        try (Connection connection = dataSource.getConnection();
                PreparedStatement statement = connection.prepareStatement(sql);
                ResultSet rows = statement.executeQuery()) {
            assertTrue(rows.next(), sql);
            return rows.getLong(1);
        }
    }

    private record Fixture(long presupuestoId, long rubroId) {}

    private record Column(String type, String nullability, String defaultExpression, String identity) {}
}
