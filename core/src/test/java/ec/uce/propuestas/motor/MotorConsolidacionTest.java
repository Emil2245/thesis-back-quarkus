package ec.uce.propuestas.motor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import com.fasterxml.jackson.databind.JsonNode;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;

/**
 * Casos de referencia del presupuesto completo (plan 046), con los 298 rubros y sus APU publicados.
 *
 * GM-19: total general; GM-20: los 7 capítulos raíz; GM-21: el precio unitario de cada rubro.
 * Ninguno usa tolerancias, APU sustitutos ni listas de excepciones.
 * GM-24: omitido, la muestra de EMELNORTE no trae filas de APU.
 */
class MotorConsolidacionTest {

    private static final ParametrosCalculo P_TULCAN =
            new ParametrosCalculo(new BigDecimal("0.0500"), new BigDecimal("0.1800"));

    // ── GM-19 ──────────────────────────────────────────────────────────────

    /**
     * GM-19: consolidar → totalGeneral == $395,115.32 (workbook's TOTAL).
     * The version includes the 298 rubros, each one with its published APU.
     */
    @Test
    void GM_19_total_general_tulcan() throws Exception {
        VersionSnapshot version = Fixtures.versionPublicada(P_TULCAN);
        VersionCalculada result = Motor.consolidar(version);

        BigDecimal expected = new BigDecimal("395115.32");
        BigDecimal actual2dp = result.totalGeneral().setScale(2, RoundingMode.HALF_UP);

        assertEquals(
                0, expected.compareTo(actual2dp), "totalGeneral rounded 2dp should be 395115.32, got " + actual2dp);
    }

    // ── GM-20 ──────────────────────────────────────────────────────────────

    /**
     * GM-20: all 7 root chapter totals match the presupuesto fixture (rounded 2dp).
     */
    @Test
    void GM_20_totales_capitulos_raiz_tulcan() throws Exception {
        VersionSnapshot version = Fixtures.versionPublicada(P_TULCAN);
        VersionCalculada result = Motor.consolidar(version);

        // Expected root chapter totals (from presupuesto fixture, verified by summing rubro prices):
        Map<String, BigDecimal> expectedByItem = new HashMap<>();
        expectedByItem.put("1", new BigDecimal("158908.05")); // SISTEMA ARQUITECTONICO
        expectedByItem.put("2", new BigDecimal("39871.59")); // SISTEMA ELECTRICO
        expectedByItem.put("3", new BigDecimal("18797.60")); // SISTEMA ELECTRONICO
        expectedByItem.put("4", new BigDecimal("12608.34")); // SISTEMA HIDROSANITARIO
        expectedByItem.put("5", new BigDecimal("155519.26")); // SISTEMA MECANICO
        expectedByItem.put("6", new BigDecimal("1777.19")); // IMPACTO AMBIENTAL Y SEG. INDUSTRIAL
        expectedByItem.put("7", new BigDecimal("7633.29")); // SISTEMA ESTRUCTURAL

        // Build lookup: item → total from result
        Map<String, BigDecimal> actualByItem = new HashMap<>();
        for (CapituloConTotal cap : result.capitulos()) {
            if (cap.depth() == 1) {
                actualByItem.put(cap.item(), cap.total().setScale(2, RoundingMode.HALF_UP));
            }
        }

        for (Map.Entry<String, BigDecimal> entry : expectedByItem.entrySet()) {
            String item = entry.getKey();
            BigDecimal expected = entry.getValue();
            BigDecimal actual = actualByItem.get(item);
            assertNotNull(actual, "Chapter " + item + " not found in result");
            assertEquals(
                    0,
                    expected.compareTo(actual),
                    "Chapter " + item + " total: expected=" + expected + " actual=" + actual);
        }
    }

    // ── GM-21 ──────────────────────────────────────────────────────────────

    /** GM-21: el PU de los 298 rubros es el del presupuesto publicado. */
    @Test
    void GM_21_rubro_precioUnitario_es_el_publicado() throws Exception {
        List<RubroConPrecio> calculados =
                Motor.consolidar(Fixtures.versionPublicada(P_TULCAN)).rubros();
        // El orden de recorrido puede diferir del impreso: se comparan como multiconjuntos (código, PU).
        List<String> esperados = new ArrayList<>();
        for (JsonNode row : Fixtures.loadJson(Fixtures.PRESUPUESTO)) {
            if (!"rubro".equals(row.get("kind").asText())) continue;
            // 501ADN (6.6) guarda 71.1947 en la copia del libro; el presupuesto firmado imprime 71.19.
            BigDecimal pu = Fixtures.bigDecimalOrNull(row, "precioUnitario").setScale(2, RoundingMode.HALF_UP);
            esperados.add(row.get("codigo").asText() + "=" + pu);
        }
        assertEquals(298, esperados.size());
        assertEquals(
                esperados.stream().sorted().toList(),
                calculados.stream()
                        .map(r -> r.codigo() + "=" + r.precioUnitario())
                        .sorted()
                        .toList());
    }

    // ── GM-24 ──────────────────────────────────────────────────────────────

    /**
     * GM-24: EMELNORTE (alumbrado público) fixture has no APU line data.
     *
     * Inspection of apus-sample-expansi-n-de-alumbrado-publico.json confirms all entries
     * have codigo=null and secciones=[] (empty). The fixture cannot be wired into
     * Motor.consolidar. This is an upstream fixture bug in thesis-docs/plan/domain/_artifacts/.
     * GM-24 will be enabled when the fixture is repaired.
     */
    @Test
    @Disabled("EMELNORTE fixture has no APU line data — upstream fixture bug "
            + "in thesis-docs/plan/domain/_artifacts/. GM-24 will be enabled "
            + "when the fixture is repaired.")
    void GM_24_totales_recursivos_emelnorte_alumbrado() {
        // Placeholder — see @Disabled reason.
    }
}
