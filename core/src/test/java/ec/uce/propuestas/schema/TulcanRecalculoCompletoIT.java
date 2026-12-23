package ec.uce.propuestas.schema;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import ec.uce.propuestas.cronograma.dto.PeriodoValorizadoResponse;
import ec.uce.propuestas.cronograma.export.CronogramaExportPreflightService;
import ec.uce.propuestas.cronograma.export.FormatoExportacion;
import ec.uce.propuestas.cronograma.repository.ActividadRepository;
import ec.uce.propuestas.cronograma.service.PresupuestoFingerprint;
import ec.uce.propuestas.cronograma.service.VistasCronogramaService;
import ec.uce.propuestas.presupuesto.dto.PresupuestoVersionCrearRequest;
import ec.uce.propuestas.presupuesto.service.VersionadoService;
import ec.uce.propuestas.recalculo.RecalculoPendiente;
import ec.uce.propuestas.recalculo.RecalculoService;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.function.Function;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;

/**
 * El caso Tulcán sembrado reproduce el proceso publicado COTO-CSB-TU-2025-001 (plan 046): tras las
 * migraciones y el recálculo, cada APU guardado cuesta lo que imprimió la entidad y el presupuesto
 * suma 395 115.32. Una versión nueva, recalculada desde sus filas, da exactamente lo mismo.
 */
@QuarkusTest
class TulcanRecalculoCompletoIT {

    @Inject
    DataSource ds;

    @Inject
    VersionadoService versionado;

    @Inject
    RecalculoPendiente recalculoPendiente;

    @Inject
    RecalculoService recalculo;

    @Inject
    VistasCronogramaService vistas;

    @Inject
    CronogramaExportPreflightService preflight;

    @Inject
    ActividadRepository actividades;

    @Test
    void el_caso_guardado_y_una_version_nueva_coinciden_con_lo_publicado() throws Exception {
        Flyway.configure()
                .dataSource(ds)
                .locations("classpath:db/migration")
                .cleanDisabled(false)
                .load()
                .clean();
        Flyway.configure()
                .dataSource(ds)
                .locations("classpath:db/migration")
                .load()
                .migrate();

        assertEquals(2, recalculoPendiente.procesar());
        assertEquals(0, recalculoPendiente.procesar(), "el recálculo se hace una sola vez");
        coincideConLoPublicado(1);

        // Ir a otros indirectos y volver no mueve ningún mes (plan 051).
        long tulcan = Long.parseLong(
                leerString("SELECT id::text FROM proyecto WHERE nombre_proyecto = 'Cetro Médico Tulcán'"));
        String avances = "SELECT string_agg(avance_por_periodo::text, ';' ORDER BY a.id) FROM actividad a "
                + "JOIN cronograma c ON c.id = a.cronograma_id JOIN presupuesto p ON p.id = c.presupuesto_id "
                + "WHERE p.proyecto_id = " + tulcan;
        String antes = leerString(avances);
        for (String indirectos : List.of("0.21", "0.07", "0.18")) {
            try (Connection c = ds.getConnection();
                    Statement st = c.createStatement()) {
                st.execute("UPDATE parametros_proyecto SET porcentaje_indirecto = " + indirectos
                        + " WHERE proyecto_id = " + tulcan);
            }
            recalculo.recalcularHmProyecto(tulcan);
        }
        assertEquals(antes, leerString(avances));
        coincideConLoPublicado(1);

        long ownerId = Long.parseLong(
                leerString("SELECT usuario_id FROM proyecto WHERE nombre_proyecto = 'Cetro Médico Tulcán'"));
        UUID proyecto = UUID.fromString(
                leerString("SELECT public_id::text FROM proyecto WHERE nombre_proyecto = 'Cetro Médico Tulcán'"));
        UUID origen = UUID.fromString(
                leerString(
                        "SELECT p.public_id::text FROM presupuesto p "
                                + "JOIN proyecto y ON y.id = p.proyecto_id WHERE y.nombre_proyecto = 'Cetro Médico Tulcán' AND p.version = 1"));

        versionado.copiarVersion(
                proyecto, origen, new PresupuestoVersionCrearRequest(origen, "TC_P32 caracterizacion"), ownerId);

        coincideConLoPublicado(2);
    }

    private void coincideConLoPublicado(int version) throws Exception {
        String v = "(SELECT p.id FROM presupuesto p JOIN proyecto y ON y.id = p.proyecto_id "
                + "WHERE y.nombre_proyecto = 'Cetro Médico Tulcán' AND p.version = " + version + ")";

        Map<String, String> publicados = new TreeMap<>();
        try (var in = getClass().getResourceAsStream("/motor/fixtures/apus-publicados-coto-csb-tu-2025-001.json")) {
            for (JsonNode a : new ObjectMapper().readTree(in)) {
                publicados.put(
                        a.get("codigo").asText(),
                        a.get("costoDirecto").asText() + "|"
                                + a.get("costoIndirecto").asText() + "|"
                                + a.get("costoTotal").asText());
            }
        }
        // Código del presupuesto distinto del de la hoja de APU publicada.
        publicados.put("500BFU", publicados.get("500CND"));
        publicados.put("500BFV", publicados.get("500CNE"));

        int comparados = 0;
        try (Connection c = ds.getConnection();
                Statement st = c.createStatement();
                ResultSet rs = st.executeQuery("SELECT a.codigo, concat_ws('|', round(a.costo_directo, 2), "
                        + "round(a.costo_indirecto, 2), round(a.costo_total, 2)), "
                        + "r.precio_unitario = a.costo_total AND a.costo_total = round(a.costo_total, 2), "
                        + "a.costo_directo = (SELECT sum(d.costo) FROM apu_detalle d JOIN apu_seccion s "
                        + "ON s.id = d.seccion_id WHERE s.apu_id = a.id) "
                        + "FROM apu a JOIN rubro r ON r.apu_id = a.id WHERE a.presupuesto_id = " + v)) {
            while (rs.next()) {
                String codigo = rs.getString(1);
                // Seis códigos se repiten en el presupuesto; la semilla distingue el segundo con «-B».
                assertEquals(publicados.get(codigo.replace("-B", "")), rs.getString(2), codigo);
                assertTrue(rs.getBoolean(3), codigo + ": PU = costo total, con 2 decimales");
                assertTrue(rs.getBoolean(4), codigo + ": CD = suma de las filas guardadas");
                comparados++;
            }
        }
        assertEquals(298, comparados);

        // 395 115.3155 se imprime 395 115.32, igual que el presupuesto publicado.
        assertEquals("395115.315500", leerString("SELECT total::text FROM presupuesto WHERE id = " + v));
        assertEquals(
                "395115.315500",
                leerString("SELECT sum(r.precio_total)::text FROM rubro r JOIN capitulo c ON c.id = r.capitulo_id "
                        + "WHERE c.presupuesto_id = " + v));
        assertEquals(
                "158908.05|39871.59|18797.60|12608.34|155519.26|1777.19|7633.29",
                leerString("SELECT string_agg(round(total, 2)::text, '|' ORDER BY orden) FROM capitulo "
                        + "WHERE parent_id IS NULL AND presupuesto_id = " + v));

        // Los 6 meses del cronograma firmado, con los importes del presupuesto (plan 047).
        long owner = Long.parseLong(
                leerString("SELECT usuario_id FROM proyecto WHERE nombre_proyecto = 'Cetro Médico Tulcán'"));
        var cronograma = vistas.obtenerVistas(
                UUID.fromString(leerString("SELECT public_id::text FROM cronograma WHERE presupuesto_id = " + v)),
                owner);
        var valorizado = cronograma.valorizado();
        assertEquals("COMPLETO", cronograma.gantt().cronograma().estadoDistribucion());
        assertEquals(
                List.of("17093.01", "25197.08", "7862.82", "45066.95", "71818.76", "228076.70"),
                importes(valorizado.periodos(), PeriodoValorizadoResponse::montoParcial));
        assertEquals(
                List.of("17093.01", "42290.09", "50152.91", "95219.86", "167038.62", "395115.32"),
                importes(valorizado.periodos(), PeriodoValorizadoResponse::montoAcumulado));
        assertEquals(
                List.of("4.33", "10.70", "12.69", "24.10", "42.28", "100.00"),
                importes(valorizado.periodos(), PeriodoValorizadoResponse::porcentajeAcumulado));
        assertEquals("395115.315500", valorizado.totales().montoTotalGeneral());
        assertEquals(6, cronograma.gantt().cronograma().numeroPeriodos());

        // La semilla lo trae revisado para estos precios: no sale el aviso de desactualizado.
        assertEquals(
                huella(Long.parseLong(leerString("SELECT " + v + "::text"))),
                leerString("SELECT presupuesto_fingerprint_revisado FROM cronograma WHERE presupuesto_id = " + v));
        assertFalse(cronograma.gantt().cronograma().desactualizado());
        UUID presupuesto = UUID.fromString(leerString("SELECT public_id::text FROM presupuesto WHERE id = " + v));
        for (FormatoExportacion formato : FormatoExportacion.values()) {
            var preflight = this.preflight.evaluarPreflight(presupuesto, owner, formato);
            assertTrue(preflight.exportable(), formato.name());
            assertEquals(List.of(), preflight.warnings(), formato.name());
        }
    }

    private String huella(long presupuestoId) {
        return PresupuestoFingerprint.calcular(actividades.listarSnapshotPresupuesto(presupuestoId).stream()
                .map(f -> new PresupuestoFingerprint.RubroSnapshot(
                        (String) f[0], (String) f[1], (String) f[2], (BigDecimal) f[3]))
                .toList());
    }

    private static List<String> importes(
            List<PeriodoValorizadoResponse> periodos, Function<PeriodoValorizadoResponse, String> campo) {
        return periodos.stream()
                .map(p -> new BigDecimal(campo.apply(p))
                        .setScale(2, RoundingMode.HALF_UP)
                        .toPlainString())
                .toList();
    }

    private String leerString(String sql) throws Exception {
        try (Connection c = ds.getConnection();
                Statement st = c.createStatement();
                ResultSet rs = st.executeQuery(sql)) {
            rs.next();
            return rs.getString(1);
        }
    }
}
