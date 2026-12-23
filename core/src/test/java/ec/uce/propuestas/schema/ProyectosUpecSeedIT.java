package ec.uce.propuestas.schema;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import ec.uce.propuestas.cronograma.export.CronogramaExportPreflightService;
import ec.uce.propuestas.cronograma.export.FormatoExportacion;
import ec.uce.propuestas.cronograma.service.VistasCronogramaService;
import ec.uce.propuestas.recalculo.RecalculoService;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;

/**
 * Los dos proyectos de la UPEC que siembran V035 y V036 (plan 052): una base nueva los trae completos,
 * con los importes que calculó el sistema, y recalcularlos no cambia ninguna cifra.
 */
@QuarkusTest
class ProyectosUpecSeedIT {

    private static final String PEQUENO = "LICO-UPEC-2026-004";
    private static final String GRANDE = "RE-CEP-UPEC-2025-014";

    @Inject
    DataSource ds;

    @Inject
    RecalculoService recalculo;

    @Inject
    VistasCronogramaService vistas;

    @Inject
    CronogramaExportPreflightService preflight;

    @Test
    void una_base_nueva_trae_los_dos_proyectos_y_recalcular_no_cambia_ninguna_cifra() throws Exception {
        limpiar();
        migrar("latest");

        assertEquals(
                List.of(PEQUENO + "|FINALIZADO|john@uce.edu.ec|26|0", GRANDE + "|FINALIZADO|john@uce.edu.ec|611|0"),
                leer(
                        "SELECT concat_ws('|', y.codigo, y.estado, u.email, "
                                + "(SELECT count(*) FROM insumo i JOIN base_insumos b ON b.id = i.base_id WHERE b.proyecto_id = y.id), "
                                + "(SELECT count(*) FROM firmante f WHERE f.proyecto_id = y.id)) "
                                + "FROM proyecto y JOIN usuario u ON u.id = y.usuario_id WHERE y.codigo LIKE '%UPEC%' ORDER BY y.id"));

        // Versión, vigente, total, capítulos, APU, secciones, detalles, rubros y actividades.
        assertEquals(
                List.of("1|t|603591.860000|1|11|44|65|11|11", "2|f|567376.320000|1|11|44|65|11|11"),
                versiones(PEQUENO));
        assertEquals(List.of("1|t|3299999.905614|130|818|3272|5672|818|818"), versiones(GRANDE));

        // Regla de redondeo de cada proyecto: fila, costo directo, indirecto, precio, renglón y empates.
        assertEquals(
                List.of("2|-|-|5|2|HALF_UP", "4|2|2|2|-|HALF_EVEN"),
                leer("SELECT concat_ws('|', redondeo_costo_fila, coalesce(redondeo_costo_directo::text, '-'), "
                        + "coalesce(redondeo_costo_indirecto::text, '-'), redondeo_precio_unitario, "
                        + "coalesce(redondeo_renglon::text, '-'), redondeo_empates) FROM parametros_proyecto pp "
                        + "JOIN proyecto y ON y.id = pp.proyecto_id WHERE y.codigo LIKE '%UPEC%' ORDER BY y.id"));

        // La fila del martillo del APU 1 queda como la calcula el sistema; el original imprime 1.45.
        assertEquals(
                List.of("1.460000", "1.460000"),
                leer("SELECT d.costo FROM apu_detalle d JOIN insumo i ON i.id = d.insumo_id "
                        + "JOIN apu_seccion s ON s.id = d.seccion_id JOIN apu a ON a.id = s.apu_id "
                        + "JOIN presupuesto p ON p.id = a.presupuesto_id JOIN proyecto y ON y.id = p.proyecto_id "
                        + "WHERE y.codigo = '" + PEQUENO
                        + "' AND a.codigo = '1' AND i.descripcion = 'Martillo neumatico'"));

        // Los cuatro montos deducidos siguen señalados en la fila que ve el usuario.
        assertEquals(
                List.of("293|11.276100", "654|63.180000", "655|60.665000", "656|60.665000"),
                leer("SELECT a.codigo || '|' || d.costo FROM apu_detalle d JOIN apu_seccion s ON s.id = d.seccion_id "
                        + "JOIN apu a ON a.id = s.apu_id WHERE d.descripcion = 'Materiales no impresos en el original "
                        + "(ficha ' || a.codigo || ', monto deducido)' ORDER BY a.codigo::int"));

        cronogramasCompletos();

        for (String codigo : List.of(PEQUENO, GRANDE)) {
            Map<String, List<String>> antes = cifras(codigo);
            long proyecto = Long.parseLong(uno("SELECT id FROM proyecto WHERE codigo = '" + codigo + "'"));
            QuarkusTransaction.requiringNew().timeout(300).run(() -> recalculo.recalcularHmProyecto(proyecto));
            Map<String, List<String>> despues = cifras(codigo);
            for (String tabla : antes.keySet()) {
                assertFalse(antes.get(tabla).isEmpty(), codigo + ": " + tabla);
                assertEquals(antes.get(tabla), despues.get(tabla), codigo + ": " + tabla);
            }
        }
        cronogramasCompletos();
    }

    /** En una base ya instalada no se repite un proyecto que la cuenta ya tenía ni falla si no hay cuenta. */
    @Test
    void no_duplica_un_proyecto_existente_ni_exige_la_cuenta() throws Exception {
        limpiar();
        migrar("34");
        ejecutar("INSERT INTO proyecto (usuario_id, nombre_proyecto, codigo, anio, direccion_institucional) "
                + "SELECT id, 'Cargado a mano', '" + PEQUENO + "', 2026, 'UPEC' FROM usuario "
                + "WHERE email = 'john@uce.edu.ec'");
        migrar("35");
        assertEquals(
                List.of("Cargado a mano"),
                leer("SELECT nombre_proyecto FROM proyecto WHERE codigo = '" + PEQUENO + "'"));

        ejecutar("UPDATE usuario SET email = 'otra@uce.edu.ec' WHERE email = 'john@uce.edu.ec'");
        migrar("36");
        assertEquals(List.of(), leer("SELECT nombre_proyecto FROM proyecto WHERE codigo = '" + GRANDE + "'"));
        assertEquals("0", uno("SELECT count(*) FROM apu WHERE public_id::text LIKE '0192f6c4-7c8a-7abc-803%'"));
    }

    private void cronogramasCompletos() throws Exception {
        List<String> filas = leer("SELECT concat_ws('|', c.public_id, p.public_id, y.usuario_id, y.codigo) "
                + "FROM cronograma c JOIN presupuesto p ON p.id = c.presupuesto_id "
                + "JOIN proyecto y ON y.id = p.proyecto_id WHERE y.codigo LIKE '%UPEC%' ORDER BY p.id");
        assertEquals(3, filas.size());
        for (String fila : filas) {
            String[] f = fila.split("\\|");
            assertEquals(
                    "0|100.00000000",
                    uno("SELECT count(*) FILTER (WHERE a.id IS NULL) || '|' || sum(a.peso_ponderado) FROM rubro r "
                            + "JOIN capitulo c ON c.id = r.capitulo_id JOIN presupuesto p ON p.id = c.presupuesto_id "
                            + "LEFT JOIN actividad a ON a.rubro_id = r.id AND a.cronograma_id = "
                            + "(SELECT id FROM cronograma WHERE presupuesto_id = p.id) "
                            + "WHERE p.public_id = '" + f[1] + "'"),
                    f[3] + ": todos los rubros enlazados y pesos al 100 %");
            long owner = Long.parseLong(f[2]);
            var cronograma =
                    vistas.obtenerVistas(UUID.fromString(f[0]), owner).gantt().cronograma();
            assertEquals("COMPLETO", cronograma.estadoDistribucion(), f[3]);
            assertFalse(cronograma.desactualizado(), f[3]);
            for (FormatoExportacion formato : FormatoExportacion.values()) {
                var revision = preflight.evaluarPreflight(UUID.fromString(f[1]), owner, formato);
                // El original no publica la fecha de inicio y no se inventa: solo falta para el XML de Project.
                assertEquals(
                        formato == FormatoExportacion.MSPDI ? List.of("mspdi-fecha-inicio-requerida") : List.of(),
                        revision.bloqueos().stream().map(b -> b.codigo()).toList(),
                        f[3] + " " + formato);
                assertEquals(List.of(), revision.warnings(), f[3] + " " + formato);
            }
        }
    }

    private List<String> versiones(String codigo) throws Exception {
        return leer("SELECT concat_ws('|', p.version, p.es_vigente, p.total, "
                + "(SELECT count(*) FROM capitulo c WHERE c.presupuesto_id = p.id), "
                + "(SELECT count(*) FROM apu a WHERE a.presupuesto_id = p.id), "
                + "(SELECT count(*) FROM apu_seccion s JOIN apu a ON a.id = s.apu_id WHERE a.presupuesto_id = p.id), "
                + "(SELECT count(*) FROM apu_detalle d JOIN apu_seccion s ON s.id = d.seccion_id "
                + "JOIN apu a ON a.id = s.apu_id WHERE a.presupuesto_id = p.id), "
                + "(SELECT count(*) FROM rubro r JOIN capitulo c ON c.id = r.capitulo_id WHERE c.presupuesto_id = p.id), "
                + "(SELECT count(*) FROM actividad x JOIN cronograma c ON c.id = x.cronograma_id "
                + "WHERE c.presupuesto_id = p.id)) "
                + "FROM presupuesto p JOIN proyecto y ON y.id = p.proyecto_id WHERE y.codigo = '" + codigo
                + "' ORDER BY p.version");
    }

    /** Todo lo que escribe un recálculo, con los decimales guardados. */
    private Map<String, List<String>> cifras(String codigo) throws Exception {
        String versiones = "(SELECT p.id FROM presupuesto p JOIN proyecto y ON y.id = p.proyecto_id WHERE y.codigo = '"
                + codigo + "')";
        String apus = "JOIN apu a ON a.id = s.apu_id WHERE a.presupuesto_id IN " + versiones;
        Map<String, List<String>> r = new LinkedHashMap<>();
        r.put(
                "presupuesto",
                leer("SELECT version || '|' || total FROM presupuesto WHERE id IN " + versiones + " ORDER BY id"));
        r.put(
                "capitulo",
                leer("SELECT item || '|' || total FROM capitulo WHERE presupuesto_id IN " + versiones
                        + " ORDER BY id"));
        r.put(
                "apu",
                leer("SELECT concat_ws('|', codigo, costo_directo, costo_indirecto, costo_total, precio_unitario) "
                        + "FROM apu WHERE presupuesto_id IN " + versiones + " ORDER BY id"));
        r.put(
                "apu_seccion",
                leer("SELECT concat_ws('|', a.codigo, s.tipo, s.subtotal) FROM apu_seccion s " + apus
                        + " ORDER BY s.id"));
        r.put(
                "apu_detalle",
                leer("SELECT concat_ws('|', a.codigo, d.descripcion, d.costo_hora, d.costo) "
                        + "FROM apu_detalle d JOIN apu_seccion s ON s.id = d.seccion_id " + apus + " ORDER BY d.id"));
        r.put(
                "rubro",
                leer("SELECT concat_ws('|', r.item, r.cantidad, r.precio_unitario, r.precio_total) FROM rubro r "
                        + "JOIN capitulo c ON c.id = r.capitulo_id WHERE c.presupuesto_id IN " + versiones
                        + " ORDER BY r.id"));
        r.put(
                "actividad",
                leer("SELECT concat_ws('|', x.peso_ponderado, x.avance_por_periodo) FROM actividad x "
                        + "JOIN cronograma c ON c.id = x.cronograma_id WHERE c.presupuesto_id IN " + versiones
                        + " ORDER BY x.id"));
        return r;
    }

    private void limpiar() {
        Flyway.configure()
                .dataSource(ds)
                .locations("classpath:db/migration")
                .cleanDisabled(false)
                .load()
                .clean();
    }

    private void migrar(String hasta) {
        Flyway.configure()
                .dataSource(ds)
                .locations("classpath:db/migration")
                .target(hasta)
                .load()
                .migrate();
    }

    private void ejecutar(String sql) throws Exception {
        try (Connection c = ds.getConnection();
                Statement st = c.createStatement()) {
            st.execute(sql);
        }
    }

    private String uno(String sql) throws Exception {
        List<String> filas = leer(sql);
        assertEquals(1, filas.size(), sql);
        return filas.getFirst();
    }

    private List<String> leer(String sql) throws Exception {
        try (Connection c = ds.getConnection();
                Statement st = c.createStatement();
                ResultSet rs = st.executeQuery(sql)) {
            List<String> filas = new ArrayList<>();
            while (rs.next()) filas.add(rs.getString(1));
            return filas;
        }
    }
}
