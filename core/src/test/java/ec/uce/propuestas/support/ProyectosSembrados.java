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
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;

/**
 * Base recién migrada, con las cuentas de prueba, el catálogo y los ejemplos de {@code semillas/}, para probar
 * con tamaños de verdad (plan 054). Tulcán es de john y no se puede copiar; los de la UPEC son del administrador.
 */
public final class ProyectosSembrados {

    /** 11 APU y dos versiones. */
    public static final String LICO = "LICO-UPEC-2026-004";

    /** 298 APU. */
    public static final String TULCAN = "CMT-2023";

    /** 818 APU y 130 capítulos. */
    public static final String RECEP = "RE-CEP-UPEC-2025-014";

    public static final String ADMIN = CuentasDePrueba.ADMIN;

    /** Contenido de una versión, con cada fila identificada por su clave y sin ids ni fechas de escritura. */
    private static final String CONTENIDO = """
            SELECT concat_ws(' | ', 'capitulo', c.item, padre.item, c.orden,
                             to_jsonb(c) - '{id,public_id,presupuesto_id,parent_id}'::text[])
            FROM capitulo c LEFT JOIN capitulo padre ON padre.id = c.parent_id WHERE c.presupuesto_id = :v
            UNION ALL
            SELECT concat_ws(' | ', 'apu', to_jsonb(a) - '{id,public_id,presupuesto_id,created_at,updated_at}'::text[])
            FROM apu a WHERE a.presupuesto_id = :v
            UNION ALL
            SELECT concat_ws(' | ', 'seccion', a.codigo, to_jsonb(s) - '{id,apu_id}'::text[])
            FROM apu_seccion s JOIN apu a ON a.id = s.apu_id WHERE a.presupuesto_id = :v
            UNION ALL
            SELECT concat_ws(' | ', 'detalle', a.codigo, s.tipo, INSUMO)
            FROM apu_detalle d JOIN apu_seccion s ON s.id = d.seccion_id JOIN apu a ON a.id = s.apu_id
            WHERE a.presupuesto_id = :v
            UNION ALL
            SELECT concat_ws(' | ', 'rubro', c.item, a.codigo, a.presupuesto_id = c.presupuesto_id,
                             to_jsonb(r) - '{id,public_id,capitulo_id,apu_id}'::text[])
            FROM rubro r JOIN capitulo c ON c.id = r.capitulo_id JOIN apu a ON a.id = r.apu_id
            WHERE c.presupuesto_id = :v
            UNION ALL
            SELECT concat_ws(' | ', 'cronograma', to_jsonb(k) - '{id,public_id,presupuesto_id,updated_at}'::text[])
            FROM cronograma k WHERE k.presupuesto_id = :v
            UNION ALL
            SELECT concat_ws(' | ', 'actividad', r.item, a.codigo, a.presupuesto_id = k.presupuesto_id,
                             to_jsonb(t) - '{id,public_id,cronograma_id,rubro_id}'::text[])
            FROM actividad t JOIN cronograma k ON k.id = t.cronograma_id JOIN rubro r ON r.id = t.rubro_id
            JOIN apu a ON a.id = r.apu_id WHERE k.presupuesto_id = :v
            UNION ALL
            SELECT concat_ws(' | ', 'presupuesto', PRESUPUESTO, p.porcentaje_indirecto, p.total)
            FROM presupuesto p WHERE p.id = :v
            ORDER BY 1
            """;

    /** Lo que tiene un proyecto aparte de sus versiones. */
    private static final String CONTENIDO_DE_PROYECTO = """
            SELECT concat_ws(' | ', 'proyecto', to_jsonb(y) - '{id,public_id,usuario_id,nombre_proyecto,estado,
                   disponible_para_copiar,plantilla_proyecto_origen_id,created_at,updated_at}'::text[])
            FROM proyecto y WHERE y.id = :y
            UNION ALL
            SELECT concat_ws(' | ', 'parametros', to_jsonb(q) - '{proyecto_id,updated_at}'::text[])
            FROM parametros_proyecto q WHERE q.proyecto_id = :y
            UNION ALL
            SELECT concat_ws(' | ', 'insumo', b.archivada,
                             to_jsonb(i) - '{id,public_id,base_id,created_at}'::text[])
            FROM insumo i JOIN base_insumos b ON b.id = i.base_id WHERE b.proyecto_id = :y
            UNION ALL
            SELECT concat_ws(' | ', 'pendiente de recalcular', count(*)) FROM recalculo_pendiente WHERE proyecto_id = :y
            ORDER BY 1
            """;

    private final DataSource ds;

    private ProyectosSembrados(DataSource ds) {
        this.ds = ds;
    }

    public static ProyectosSembrados migrar(DataSource ds) {
        ProyectosSembrados base = conTulcan(ds);
        base.cargarEjemplo(LICO, ADMIN);
        base.cargarEjemplo(RECEP, ADMIN);
        return base;
    }

    /** Solo las cuentas, el catálogo y el Tulcán de john. */
    public static ProyectosSembrados conTulcan(DataSource ds) {
        ProyectosSembrados base = vacia(ds);
        CuentasDePrueba.crear(ds);
        base.cargarCatalogo();
        // Otros identificadores: así cabe también el Tulcán de la semilla, en la cuenta del administrador.
        base.ejecutar("SET ejemplos.cuenta = '" + ADMIN + "'; "
                + base.semilla(TULCAN.toLowerCase()).replace("7abc-8001-", "7abc-9001-"));
        base.ejecutar("UPDATE proyecto SET disponible_para_copiar = false, "
                + "usuario_id = (SELECT id FROM usuario WHERE email = '" + CuentasDePrueba.JOHN + "')");
        return base;
    }

    /** Lo que dejan las migraciones y nada más. */
    public static ProyectosSembrados vacia(DataSource ds) {
        var flyway = Flyway.configure().dataSource(ds).locations("classpath:db/migration");
        flyway.cleanDisabled(false).load().clean();
        flyway.load().migrate();
        return new ProyectosSembrados(ds);
    }

    /** Lo mismo que {@code scripts/cargar-catalogo.sh}. Devuelve los avisos. */
    public List<String> cargarCatalogo() {
        return cargarCarpeta(Path.of("semillas/catalogo"), "");
    }

    /** Lo mismo que {@code scripts/cargar-ejemplos.sh}, con un solo ejemplo. */
    public void cargarEjemplo(String codigo, String correo) {
        ejecutar("SET ejemplos.cuenta = '" + correo + "'; " + semilla(codigo.toLowerCase()));
    }

    private String semilla(String nombre) {
        try (var archivos = Files.newDirectoryStream(Path.of("semillas/ejemplos"), "*-" + nombre + ".sql")) {
            return Files.readString(archivos.iterator().next());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Lo mismo que {@code scripts/cargar-ejemplos.sh}. Devuelve los avisos. */
    public List<String> cargarEjemplos(String correo) {
        return cargarEjemplos(Path.of("semillas"), correo);
    }

    /** Los ejemplos de otra copia de {@code semillas/}. */
    public List<String> cargarEjemplos(Path semillas, String correo) {
        return cargarCarpeta(semillas.resolve("ejemplos"), "SET ejemplos.cuenta = '" + correo + "';\n");
    }

    /** Todos los archivos de una carpeta de {@code semillas/}, en una transacción. */
    private List<String> cargarCarpeta(Path carpeta, String antes) {
        StringBuilder sql = new StringBuilder(antes);
        try (var archivos = Files.list(carpeta);
                Connection c = ds.getConnection();
                Statement st = c.createStatement()) {
            for (Path p :
                    archivos.filter(p -> p.toString().endsWith(".sql")).sorted().toList()) {
                sql.append(Files.readString(p));
            }
            st.execute(sql.toString());
            List<String> avisos = new ArrayList<>();
            for (var w = st.getWarnings(); w != null; w = w.getNextWarning()) avisos.add(w.getMessage());
            return avisos;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } catch (SQLException e) {
            throw new IllegalStateException(e.getMessage(), e);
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

    public List<String> contenidoDeVersion(long version) {
        return leer(CONTENIDO
                .replace("INSUMO", "to_jsonb(d) - '{id,public_id,seccion_id}'::text[]")
                .replace("PRESUPUESTO", "p.proyecto_id")
                .replace(":v", Long.toString(version)));
    }

    /** Todas las versiones, con cada insumo por su código: en otro proyecto tiene otro id. */
    public List<String> contenidoDeProyecto(long proyecto) {
        List<String> filas = new ArrayList<>(leer(CONTENIDO_DE_PROYECTO.replace(":y", Long.toString(proyecto))));
        for (String version :
                leer("SELECT id FROM presupuesto WHERE proyecto_id = " + proyecto + " ORDER BY version")) {
            filas.addAll(leer(CONTENIDO
                    .replace(
                            "INSUMO",
                            "(SELECT concat(i.codigo, ' de su base: ', b.proyecto_id IS NOT DISTINCT FROM " + proyecto
                                    + ") FROM insumo i JOIN base_insumos b ON b.id = i.base_id WHERE i.id = d.insumo_id), "
                                    + "to_jsonb(d) - '{id,public_id,seccion_id,insumo_id}'::text[]")
                    .replace(
                            "PRESUPUESTO",
                            "p.version, p.es_vigente, p.notas, 'copia de', "
                                    + "(SELECT concat(q.version, q.proyecto_id = p.proyecto_id) FROM presupuesto q "
                                    + "WHERE q.id = p.origen_id)")
                    .replace(":v", version)));
        }
        return filas;
    }

    public List<String> columnas(String tabla) {
        return leer("SELECT column_name FROM information_schema.columns WHERE table_schema = 'public' "
                        + "AND table_name = '" + tabla + "'")
                .stream()
                .sorted()
                .toList();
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

    /** Vuelve cuando alguna sesión espera un bloqueo. */
    public void esperarBloqueo() throws InterruptedException {
        for (int i = 0; i < 1500; i++) {
            if (!leer("SELECT pid FROM pg_stat_activity WHERE datname = current_database() "
                            + "AND wait_event_type = 'Lock'")
                    .isEmpty()) return;
            Thread.sleep(20);
        }
        throw new AssertionError("nadie llegó a esperar");
    }

    /**
     * Pide algo con un borrado hecho y sin confirmar, y lo confirma cuando la petición ya espera.
     *
     * @param que la tabla y la condición, {@code insumo WHERE …}
     */
    public <T> T mientrasSeBorra(String que, Callable<T> peticion) throws Exception {
        try (Connection admin = ds.getConnection();
                Statement st = admin.createStatement();
                var hilos = Executors.newSingleThreadExecutor()) {
            admin.setAutoCommit(false);
            try {
                assertTrue(st.executeUpdate("DELETE FROM " + que) > 0, "no hay nada que borrar: " + que);
                Future<T> respuesta = hilos.submit(peticion);
                esperarBloqueo();
                admin.commit();
                return respuesta.get();
            } finally {
                admin.rollback();
                admin.setAutoCommit(true);
            }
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
