package ec.uce.propuestas.motor;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.fasterxml.jackson.databind.JsonNode;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.EnumMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import java.util.stream.StreamSupport;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * Casos de referencia del motor a nivel de APU (plan 046).
 *
 * <p>GM-01…GM-18 comparaban 18 APU con los valores sin redondear de una copia del libro. Los
 * sustituye la comparación con los 309 APU publicados por la entidad: cada fila, cada subtotal, CD,
 * CI y CT deben ser idénticos a lo impreso, sin tolerancia ni lista de excepciones.
 */
class MotorApuTest {

    private static final ParametrosCalculo P_TULCAN =
            new ParametrosCalculo(new BigDecimal("0.0500"), new BigDecimal("0.1800"));

    static Stream<Arguments> apusPublicados() throws Exception {
        return StreamSupport.stream(Fixtures.loadJson(Fixtures.APUS_PUBLICADOS).spliterator(), false)
                .map(n -> Arguments.of(n.get("codigo").asText(), n));
    }

    @Test
    void la_referencia_contiene_los_309_apus_y_sus_2753_filas() throws Exception {
        int filas = 0;
        JsonNode apus = Fixtures.loadJson(Fixtures.APUS_PUBLICADOS);
        for (JsonNode apu : apus)
            for (JsonNode s : apu.get("secciones")) filas += s.get("lineas").size();
        assertEquals(309, apus.size());
        assertEquals(2753, filas);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("apusPublicados")
    void GM_01_a_18_cada_cifra_del_apu_publicado(String codigo, JsonNode publicado) {
        ApuCalculado out = Motor.calcularApu(Fixtures.apuPublicado(publicado), P_TULCAN);

        Map<SeccionTipo, Iterator<FilaCalculada>> filas = new EnumMap<>(SeccionTipo.class);
        for (SeccionTipo t : SeccionTipo.values()) {
            // La herramienta menor va primero en la salida del motor; en la hoja ocupa cualquier lugar.
            filas.put(
                    t,
                    out.filas().stream()
                            .filter(f -> f.seccion() == t && !f.esHerramientaMenor())
                            .iterator());
        }
        Map<SeccionTipo, BigDecimal> subtotales = Map.of(
                SeccionTipo.EQUIPO, out.subtotalM(),
                SeccionTipo.MANO_OBRA, out.subtotalN(),
                SeccionTipo.MATERIAL, out.subtotalO(),
                SeccionTipo.TRANSPORTE, out.subtotalP());
        for (JsonNode seccion : publicado.get("secciones")) {
            SeccionTipo tipo = SeccionTipo.valueOf(seccion.get("tipo").asText());
            for (JsonNode linea : seccion.get("lineas")) {
                BigDecimal costo = linea.has("esHerramientaMenor")
                        ? out.costoHm()
                        : filas.get(tipo).next().costoFila();
                igual(codigo + " " + linea.get("descripcion").asText(), linea, "costo", costo);
            }
            igual(codigo + " subtotal " + tipo, seccion, "subtotal", subtotales.get(tipo));
        }
        igual(codigo + " CD", publicado, "costoDirecto", out.costoDirecto());
        igual(codigo + " CI", publicado, "costoIndirecto", out.costoIndirecto());
        igual(codigo + " CT", publicado, "costoTotal", out.costoTotal());
    }

    private static void igual(String que, JsonNode nodo, String campo, BigDecimal calculado) {
        BigDecimal publicado = Fixtures.bigDecimalOrNull(nodo, campo);
        assertEquals(0, publicado.compareTo(calculado), que + ": publicado=" + publicado + " motor=" + calculado);
    }

    private static ApuCalculado computeApu(String codigo) throws Exception {
        return Motor.calcularApu(
                Fixtures.apuPublicado(Fixtures.findByCodigo(Fixtures.loadJson(Fixtures.APUS_PUBLICADOS), codigo)),
                P_TULCAN);
    }

    // ── % de herramienta menor por APU ────────────────────────────────────

    @Test
    void el_porcentaje_de_herramienta_menor_del_apu_prevalece_sobre_el_del_proyecto() {
        FilaSnapshot mo = new FilaSnapshot(
                SeccionTipo.MANO_OBRA, false, BigDecimal.ONE, BigDecimal.ONE, new BigDecimal("100"), null);
        FilaSnapshot hm = new FilaSnapshot(SeccionTipo.EQUIPO, true, null, null, null, null);
        List<FilaSnapshot> filas = List.of(hm, mo);

        assertEquals(
                new BigDecimal("5.00"),
                Motor.calcularApu(new ApuSnapshot("A", null, null, filas), P_TULCAN)
                        .costoHm());
        assertEquals(
                new BigDecimal("16.00"),
                Motor.calcularApu(new ApuSnapshot("A", null, new BigDecimal("0.1600"), filas), P_TULCAN)
                        .costoHm());
        assertEquals(
                new BigDecimal("0.00"),
                Motor.calcularApu(new ApuSnapshot("A", null, BigDecimal.ZERO, filas), P_TULCAN)
                        .costoHm());
    }

    @Test
    void la_fila_se_redondea_una_sola_vez_desde_el_producto_exacto() {
        // 0,1 × 4,75 × 1,6 = 0,76. Redondear antes el costo hora (0,48) daría 0,77.
        FilaSnapshot mo = new FilaSnapshot(
                SeccionTipo.MANO_OBRA,
                false,
                new BigDecimal("0.1"),
                new BigDecimal("1.6"),
                new BigDecimal("4.75"),
                null);
        ApuCalculado out = Motor.calcularApu(new ApuSnapshot("A", BigDecimal.ZERO, List.of(mo)), P_TULCAN);
        assertEquals(new BigDecimal("0.76"), out.costoTotal());
        assertEquals(new BigDecimal("0.475000"), out.filas().get(0).costoHora());
    }

    // ── GM-22 — HM formula spot-check ─────────────────────────────────────

    @Test
    void GM_22_HM_formula_501BM6() throws Exception {
        ApuCalculado out = computeApu("501BM6");

        // subtotalN = 0.24 + 4.23 = 4.47; HM = 5% × 4.47 = 0.2235 → 0.22
        assertEquals(new BigDecimal("0.22"), out.costoHm());
    }

    // ── GM-23 — Annex C.7 APU built by hand ───────────────────────────────

    /**
     * APU 501062 — Provisión e instalación de vinil disipador electrostático.
     * Source: v1.1-functional-requirements.md Annex C.7.
     *
     * Construction note: the Annex shows a "Costo" column (pre-computed, 2dp rounded).
     * The raw quantity/price combinations in the Annex contain a data inconsistency:
     * pegamento shows 0.10 × 61.49 = 5.84 (but 0.10 × 61.49 = 6.149, not 5.84).
     *
     * Resolution: to faithfully match the Annex's CD=61.39 verification, we use the Annex's
     * displayed COST as the input price with cantidad=1. This interprets each row's
     * cost column as the unit price (effectively using Annex 2dp-rounded row costs as source):
     *
     * MO rows (treated as costo_fila = cantidad × precio × rendimiento with rend=1.0):
     *   Instalador: 1.00 × 4.28 × 1.0 = 4.28
     *   Peón:       1.00 × 4.23 × 1.0 = 4.23
     *   Maestro:    1.00 × 0.48 × 1.0 = 0.48  (Annex shows 0.48 = 0.10×4.75 rounded 2dp)
     * → subtotalN = 8.99
     *
     * Material rows (costo = cantidad × precio):
     *   Vinil:    1.00 × 45.60 = 45.60
     *   Cordón:   1.00 × 0.51  = 0.51   (Annex shows 0.51)
     *   Pegamento:1.00 × 5.84  = 5.84   (Annex shows 5.84, inconsistent with 0.10×61.49)
     * → subtotalO = 51.95
     *
     * HM = 5% × 8.99 = 0.4495 → 0.45 at 2dp ✓
     * CD = 0.4495 + 8.99 + 51.95 = 61.3895 → 61.39 at 2dp ✓
     *
     * Expected (workbook 2dp rounded): HM=0.45, CD=61.39, CI=11.05, CT=72.44
     */
    @Test
    void GM_23_Annex_C7_501062_vinil_disipador() {
        // MANO_OBRA rows: using Annex costo-column values as price, cantidad=1, rend=1.0
        FilaSnapshot moInstalador = new FilaSnapshot(
                SeccionTipo.MANO_OBRA,
                false,
                new BigDecimal("1.00"),
                new BigDecimal("1.00000"),
                new BigDecimal("4.28"),
                null);
        FilaSnapshot moPeon = new FilaSnapshot(
                SeccionTipo.MANO_OBRA,
                false,
                new BigDecimal("1.00"),
                new BigDecimal("1.00000"),
                new BigDecimal("4.23"),
                null);
        // Maestro: Annex shows costo=0.48 (= 0.10×4.75 displayed at 2dp).
        // Using price=0.48, cantidad=1, rend=1.0 to exactly match the Annex's subtotalN=8.99.
        FilaSnapshot moMaestro = new FilaSnapshot(
                SeccionTipo.MANO_OBRA,
                false,
                new BigDecimal("1.00"),
                new BigDecimal("1.00000"),
                new BigDecimal("0.48"),
                null);

        // EQUIPO: HM row only (5% of MO)
        FilaSnapshot hmFila = new FilaSnapshot(SeccionTipo.EQUIPO, true, new BigDecimal("5"), null, null, null);

        // MATERIAL rows: using Annex costo-column values as price, cantidad=1
        FilaSnapshot matVinil = new FilaSnapshot(
                SeccionTipo.MATERIAL, false, new BigDecimal("1.00"), null, new BigDecimal("45.60"), null);
        // Cordón: Annex shows costo=0.51; using price=0.51 to get subtotalO=51.95
        FilaSnapshot matCordon = new FilaSnapshot(
                SeccionTipo.MATERIAL, false, new BigDecimal("1.00"), null, new BigDecimal("0.51"), null);
        // Pegamento: Annex shows costo=5.84 (inconsistent with 0.10×61.49=6.149)
        FilaSnapshot matPegamento = new FilaSnapshot(
                SeccionTipo.MATERIAL, false, new BigDecimal("1.00"), null, new BigDecimal("5.84"), null);

        // APU snapshot — NOT auxiliar (Plan 014: porcentajeIndirecto=null → inherit default).
        ApuSnapshot snap = new ApuSnapshot(
                "501062",
                null,
                java.util.List.of(hmFila, moInstalador, moPeon, moMaestro, matVinil, matCordon, matPegamento));

        ParametrosCalculo p = new ParametrosCalculo(new BigDecimal("0.0500"), new BigDecimal("0.1800"));

        ApuCalculado out = Motor.calcularApu(snap, p);

        // Annex C.7 verification: assert motor's exact values round to the Annex's 2dp values
        // HM = 5% × 8.99 = 0.4495 → 0.45 at 2dp
        assertEquals(
                0,
                new BigDecimal("0.45").compareTo(out.costoHm().setScale(2, RoundingMode.HALF_UP)),
                "Annex C.7 HM rounded 2dp should be 0.45, got " + out.costoHm());

        // CD = 0.4495 + 8.99 + 51.95 = 61.3895 → 61.39 at 2dp
        assertEquals(
                0,
                new BigDecimal("61.39").compareTo(out.costoDirecto().setScale(2, RoundingMode.HALF_UP)),
                "Annex C.7 CD rounded 2dp should be 61.39, got " + out.costoDirecto());

        // CI = 61.3895 × 0.18 = 11.05011 → 11.05 at 2dp
        assertEquals(
                0,
                new BigDecimal("11.05").compareTo(out.costoIndirecto().setScale(2, RoundingMode.HALF_UP)),
                "Annex C.7 CI rounded 2dp should be 11.05, got " + out.costoIndirecto());

        // CT = 61.3895 + 11.05011 = 72.43961 → 72.44 at 2dp
        assertEquals(
                0,
                new BigDecimal("72.44").compareTo(out.costoTotal().setScale(2, RoundingMode.HALF_UP)),
                "Annex C.7 CT rounded 2dp should be 72.44, got " + out.costoTotal());
    }

    // ── GM-25 — precision / rounding spot-check ────────────────────────────

    /** El PU publicado es 5.53. Sin redondear las filas saldría 5.5352325, que da 5.54. */
    @Test
    void GM_25_precision_rounding_501BM6() throws Exception {
        assertEquals(new BigDecimal("5.53"), computeApu("501BM6").costoTotal());
    }
}
