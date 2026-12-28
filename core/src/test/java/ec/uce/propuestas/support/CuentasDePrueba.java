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

    /** Con clave propia para el administrador, como la variable SEED_ADMIN_PASSWORD del script. */
    public static void crear(DataSource ds, String claveAdmin) {
        try (Connection c = ds.getConnection();
                Statement st = c.createStatement()) {
            st.execute("SET cuentas.clave_admin = '" + claveAdmin.replace("'", "''") + "'");
            try {
                st.execute(Files.readString(Path.of("scripts/cuentas-de-prueba.sql")));
            } finally {
                st.execute("RESET cuentas.clave_admin");
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } catch (SQLException e) {
            throw new IllegalStateException(e.getMessage(), e);
        }
    }
}
