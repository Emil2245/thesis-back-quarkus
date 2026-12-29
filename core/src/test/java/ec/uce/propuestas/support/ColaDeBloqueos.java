package ec.uce.propuestas.support;

import static org.junit.jupiter.api.Assertions.assertTrue;

import io.restassured.response.Response;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import javax.sql.DataSource;

/**
 * Ordena peticiones simultáneas sin depender del azar: retiene una fila, comprueba en PostgreSQL que
 * cada petición ya espera un bloqueo antes de lanzar la siguiente y, al soltarla, las atiende en ese orden.
 */
public final class ColaDeBloqueos implements AutoCloseable {

    private static final Duration LIMITE = Duration.ofSeconds(30);

    private static final String ESPERANDO =
            "SELECT pid FROM pg_stat_activity WHERE datname = current_database() AND wait_event_type = 'Lock'";

    private final DataSource ds;
    private final Connection retenedor;
    private final ExecutorService hilos = Executors.newCachedThreadPool();
    private final List<Future<Response>> peticiones = new ArrayList<>();

    private ColaDeBloqueos(DataSource ds, Connection retenedor) {
        this.ds = ds;
        this.retenedor = retenedor;
    }

    /** @param tabla {@code proyecto} o {@code presupuesto} */
    public static ColaDeBloqueos retener(DataSource ds, String tabla, String publicId) throws Exception {
        Connection con = ds.getConnection();
        con.setAutoCommit(false);
        try (PreparedStatement ps =
                con.prepareStatement("SELECT id FROM " + tabla + " WHERE public_id = ? FOR UPDATE")) {
            ps.setObject(1, UUID.fromString(publicId));
            assertTrue(ps.executeQuery().next());
        }
        return new ColaDeBloqueos(ds, con);
    }

    /** Lanza la petición y vuelve cuando ya está esperando un bloqueo, detrás de las anteriores. */
    public void encolar(Callable<Response> peticion) throws Exception {
        peticiones.add(hilos.submit(peticion));
        long limite = System.nanoTime() + LIMITE.toNanos();
        while (esperando() < peticiones.size()) {
            assertTrue(System.nanoTime() < limite, "la petición " + peticiones.size() + " no llegó a esperar");
            Thread.sleep(20);
        }
    }

    /**
     * La respuesta de una petición que PostgreSQL cancela por un interbloqueo: otra operación retiene algo que la
     * petición necesita y, cuando ya la espera, pide algo que la petición tiene.
     */
    public static Response interbloqueada(DataSource ds, String retiene, String pide, Callable<Response> peticion)
            throws Exception {
        try (Connection otra = ds.getConnection();
                Statement st = otra.createStatement();
                ExecutorService hilos = Executors.newSingleThreadExecutor()) {
            otra.setAutoCommit(false);
            try {
                // PostgreSQL cancela a quien antes se cansa de esperar: así es siempre la petición.
                st.execute("SET LOCAL deadlock_timeout = '1min'");
                st.execute(retiene);
                Future<Response> respuesta = hilos.submit(peticion);
                long limite = System.nanoTime() + LIMITE.toNanos();
                while (filas(otra, ESPERANDO) == 0) {
                    assertTrue(System.nanoTime() < limite, "la petición no llegó a esperar");
                    Thread.sleep(20);
                }
                st.execute(pide);
                return respuesta.get();
            } finally {
                otra.rollback();
                otra.setAutoCommit(true);
            }
        }
    }

    /** ¿Tiene alguien bloqueada alguna de las filas de {@code tabla} que cumplen la condición? */
    public boolean hayBloqueadas(String tabla, String condicion) throws Exception {
        try (Connection con = ds.getConnection()) {
            con.setAutoCommit(false);
            try {
                long todas = filas(con, "SELECT 1 FROM " + tabla + " WHERE " + condicion);
                long libres = filas(con, "SELECT 1 FROM " + tabla + " WHERE " + condicion + " FOR UPDATE SKIP LOCKED");
                assertTrue(todas > 0, "sin filas que comprobar");
                return libres < todas;
            } finally {
                con.rollback();
            }
        }
    }

    /** Suelta la fila y devuelve las respuestas en el orden en que se encolaron. */
    public List<Response> soltar() throws Exception {
        retenedor.commit();
        List<Response> respuestas = new ArrayList<>();
        for (Future<Response> peticion : peticiones) respuestas.add(peticion.get());
        return respuestas;
    }

    @Override
    public void close() throws Exception {
        retenedor.rollback();
        retenedor.setAutoCommit(true);
        retenedor.close();
        hilos.close();
    }

    private long esperando() throws Exception {
        try (Connection con = ds.getConnection()) {
            return filas(con, ESPERANDO);
        }
    }

    private static long filas(Connection con, String sql) throws Exception {
        try (PreparedStatement ps = con.prepareStatement(sql);
                ResultSet rs = ps.executeQuery()) {
            long n = 0;
            while (rs.next()) n++;
            return n;
        }
    }
}
