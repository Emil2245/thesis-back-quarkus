package ec.uce.propuestas.support;

import static org.junit.jupiter.api.Assertions.assertTrue;

import jakarta.persistence.EntityManagerFactory;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;

/**
 * Base recién migrada, con proyectos reales, para probar con tamaños de verdad (plan 054). Tulcán lo traen las
 * migraciones, a nombre de john; los de la UPEC se cargan de {@code semillas/} en la cuenta del administrador.
 */
public final class ProyectosSembrados {

    /** 11 APU y dos versiones. */
    public static final String LICO = "LICO-UPEC-2026-004";

    /** 298 APU, casi todos con precios propios. */
    public static final String TULCAN = "CMT-2023";

    /** 818 APU y 130 capítulos. */
    public static final String RECEP = "RE-CEP-UPEC-2025-014";

    public static final String ADMIN = "admin@uce.edu.ec";

    private final DataSource ds;

    private ProyectosSembrados(DataSource ds) {
        this.ds = ds;
    }

    public static ProyectosSembrados migrar(DataSource ds) {
        var flyway = Flyway.configure().dataSource(ds).locations("classpath:db/migration");
        flyway.cleanDisabled(false).load().clean();
        flyway.load().migrate();
        ProyectosSembrados base = new ProyectosSembrados(ds);
        base.cargarEjemplo(LICO, ADMIN);
        base.cargarEjemplo(RECEP, ADMIN);
        return base;
    }

    /** Lo mismo que {@code scripts/cargar-ejemplos.sh}, con un solo archivo de {@code semillas/}. */
    public void cargarEjemplo(String codigo, String correo) {
        try (var archivos = Files.newDirectoryStream(Path.of("semillas"), "*-" + codigo.toLowerCase() + ".sql")) {
            String semilla = Files.readString(archivos.iterator().next());
            ejecutar("SET ejemplos.cuenta = '" + correo + "'; " + semilla);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public record Version(long proyectoId, UUID proyecto, long id, UUID publicId, long usuarioId) {}

    public Version version(String codigo, int version) {
        String[] f =
                leer("SELECT concat_ws('|', y.id, y.public_id, p.id, p.public_id, y.usuario_id) FROM presupuesto p "
                                + "JOIN proyecto y ON y.id = p.proyecto_id WHERE y.codigo = '" + codigo
                                + "' AND p.version = "
                                + version)
                        .getFirst()
                        .split("\\|");
        return new Version(
                Long.parseLong(f[0]),
                UUID.fromString(f[1]),
                Long.parseLong(f[2]),
                UUID.fromString(f[3]),
                Long.parseLong(f[4]));
    }

    /** Primera columna de cada fila, como texto. */
    public List<String> leer(String sql) {
        try (Connection c = ds.getConnection();
                Statement st = c.createStatement();
                ResultSet rs = st.executeQuery(sql)) {
            List<String> filas = new ArrayList<>();
            while (rs.next()) filas.add(rs.getString(1));
            return filas;
        } catch (SQLException e) {
            throw new IllegalStateException(
                    e.getMessage() + ": " + sql.lines().findFirst().orElse(""), e);
        }
    }

    public void ejecutar(String sql) {
        try (Connection c = ds.getConnection();
                Statement st = c.createStatement()) {
            st.execute(sql);
        } catch (SQLException e) {
            throw new IllegalStateException(
                    e.getMessage() + ": " + sql.lines().findFirst().orElse(""), e);
        }
    }

    /** Sentencias que prepara Hibernate mientras corre la acción. */
    public static long consultas(EntityManagerFactory fabrica, Runnable accion) {
        Statistics s = estadisticas(fabrica);
        accion.run();
        assertTrue(s.getPrepareStatementCount() > 0, "no se contó ninguna consulta");
        return s.getPrepareStatementCount();
    }

    /** A cero y encendidas: apagadas, que es como arrancan, todos los contadores dan 0. */
    public static Statistics estadisticas(EntityManagerFactory fabrica) {
        Statistics s = fabrica.unwrap(SessionFactory.class).getStatistics();
        s.setStatisticsEnabled(true);
        s.clear();
        return s;
    }
}
