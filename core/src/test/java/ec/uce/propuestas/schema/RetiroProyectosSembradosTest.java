package ec.uce.propuestas.schema;

import static org.junit.jupiter.api.Assertions.assertEquals;

import ec.uce.propuestas.cronograma.NormalizeAdvanceMapsMigrationTest;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.TestProfile;
import jakarta.inject.Inject;
import java.sql.SQLException;
import java.util.Map;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** Plan 057 — V036 borra los dos proyectos de prueba de V004 solo si nadie los tocó. */
@QuarkusTest
@TestProfile(RetiroProyectosSembradosTest.AisladoProfile.class)
class RetiroProyectosSembradosTest {
    private static final String DE_JOHN = "(SELECT id FROM proyecto WHERE codigo = 'UCE-CON-2026-B')";
    private static final String VERSION = "(SELECT id FROM presupuesto WHERE proyecto_id = " + DE_JOHN + ")";

    @Inject
    DataSource dataSource;

    @BeforeEach
    void hastaV035() {
        flyway("35").clean();
        flyway("35").migrate();
    }

    @Test
    void intactos_se_retiran_y_tulcan_se_queda() throws Exception {
        assertEquals("CMT-2023,UCE-CON-2026-A,UCE-CON-2026-B", codigos());
        flyway("36").migrate();
        assertEquals("CMT-2023", codigos());
    }

    @Test
    void parametros_sin_ninguna_version_no_cuentan() throws Exception {
        ejecutar("UPDATE parametros_proyecto SET updated_at = now() "
                + "WHERE proyecto_id = (SELECT id FROM proyecto WHERE codigo = 'UCE-CON-2026-A')");
        flyway("36").migrate();
        assertEquals("CMT-2023", codigos());
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "UPDATE rubro SET cantidad = cantidad + 1 WHERE item = '1.1.1' AND capitulo_id IN "
                        + "(SELECT id FROM capitulo WHERE presupuesto_id = " + VERSION + ")",
                "UPDATE capitulo SET descripcion = 'Otro' WHERE item = '1' AND presupuesto_id = " + VERSION,
                "UPDATE apu_detalle SET cantidad = cantidad + 1 WHERE seccion_id IN (SELECT s.id FROM apu_seccion s "
                        + "JOIN apu a ON a.id = s.apu_id WHERE a.presupuesto_id = " + VERSION + ")",
                "UPDATE actividad SET avance_por_periodo = '{}' WHERE cronograma_id IN "
                        + "(SELECT id FROM cronograma WHERE presupuesto_id = " + VERSION + ")",
                "UPDATE firmante SET cargo = 'Otro' WHERE proyecto_id = " + DE_JOHN,
                "UPDATE parametros_proyecto SET updated_at = now() WHERE proyecto_id = " + DE_JOHN,
                "UPDATE proyecto SET updated_at = now() WHERE codigo = 'UCE-CON-2026-B'",
                "INSERT INTO presupuesto (proyecto_id, version) VALUES (" + DE_JOHN + ", 2)"
            })
    void editado_se_queda(String cambio) throws Exception {
        ejecutar(cambio);
        flyway("36").migrate();
        assertEquals("CMT-2023,UCE-CON-2026-B", codigos());
    }

    private Flyway flyway(String target) {
        return Flyway.configure()
                .dataSource(dataSource)
                .locations("classpath:db/migration")
                .target(target)
                .cleanDisabled(false)
                .load();
    }

    private void ejecutar(String sql) throws SQLException {
        try (var c = dataSource.getConnection();
                var s = c.createStatement()) {
            s.executeUpdate(sql);
        }
    }

    private String codigos() throws SQLException {
        try (var c = dataSource.getConnection();
                var s = c.createStatement();
                var r = s.executeQuery("SELECT string_agg(codigo, ',' ORDER BY codigo) FROM proyecto")) {
            r.next();
            return r.getString(1);
        }
    }

    /** Base propia: estas pruebas la vacían y no pueden compartirla. */
    public static final class AisladoProfile implements io.quarkus.test.junit.QuarkusTestProfile {
        @Override
        public Map<String, String> getConfigOverrides() {
            var m = new java.util.HashMap<>(
                    new NormalizeAdvanceMapsMigrationTest.AisladoProfile().getConfigOverrides());
            m.put("quarkus.datasource.devservices.db-name", "retiro036");
            return m;
        }
    }
}
