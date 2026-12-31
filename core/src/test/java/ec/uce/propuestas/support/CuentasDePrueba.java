package ec.uce.propuestas.support;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import javax.sql.DataSource;

/** El administrador, John y Ana, con el mismo SQL que {@code scripts/cuentas-de-prueba.sh} (plan 059). */
public final class CuentasDePrueba {

    public static final String ADMIN = "admin@uce.edu.ec";
    public static final String JOHN = "john@uce.edu.ec";
    public static final String ANA = "ana@gmail.com";

    private CuentasDePrueba() {}

    public static void crear(DataSource ds) {
        crear(ds, "");
    }

    /** Como el script con {@code --solo-admin}. */
    public static void crearSoloAdmin(DataSource ds) {
        ejecutar(ds, "cuentas.solo_admin", "si");
    }

    /** Con clave propia para el administrador, como la variable SEED_ADMIN_PASSWORD del script. */
    public static void crear(DataSource ds, String claveAdmin) {
        ejecutar(ds, "cuentas.clave_admin", claveAdmin);
    }

    private static void ejecutar(DataSource ds, String parametro, String valor) {
        try (Connection c = ds.getConnection();
                Statement st = c.createStatement()) {
            st.execute("SET " + parametro + " = '" + valor.replace("'", "''") + "'");
            try {
                st.execute(Files.readString(Path.of("scripts/cuentas-de-prueba.sql")));
            } finally {
                st.execute("RESET " + parametro);
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } catch (SQLException e) {
            throw new IllegalStateException(e.getMessage(), e);
        }
    }
}
