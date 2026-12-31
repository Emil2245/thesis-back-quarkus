package ec.uce.propuestas.motor;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * Paso del APU al rubro (plan 046). El precio unitario es el costo total del APU, que ya tiene 2
 * decimales; el precio total se conserva a escala 6 y los totales suman esos mismos importes.
 */
class ConsolidadorFronteraTest {

    private static final BigDecimal HM = new BigDecimal("0.0500");
    private static final BigDecimal ZERO = BigDecimal.ZERO;

    /**
     * Construye un {@link VersionSnapshot} con un solo capítulo y un solo rubro.
     * El APU es un único MATERIAL con precioUnitario = {@code apuPrecioUnitario}
     * (cantidad de fila=1, rendimiento null) → el motor calcula CD = 1 × pu,
     * %CI=0 → CI=0 → CT = CD.
     */
    private static VersionSnapshot versionUnRubro(BigDecimal apuPrecioUnitario, BigDecimal cantidad) {
        FilaSnapshot fila =
                new FilaSnapshot(SeccionTipo.MATERIAL, false, BigDecimal.ONE, null, apuPrecioUnitario, null);
        // Plan 014: porcentajeIndirecto=null → motor uses default (cero en este test).
        ApuSnapshot apu = new ApuSnapshot("T1", null, List.of(fila));
        RubroSnapshot rubro = new RubroSnapshot("R-T1", cantidad, apu);
        CapituloSnapshot cap = new CapituloSnapshot("1", "Capitulo frontera", 1, List.of(), List.of(rubro));
        ParametrosCalculo params = new ParametrosCalculo(HM, ZERO);
        return new VersionSnapshot(params, List.of(cap), null);
    }

    @ParameterizedTest
    @CsvSource({
        // precio de la única fila, cantidad del rubro, PU, precio total
        "5.5352325, 10,     5.54, 55.400000",
        "5.5349999, 10,     5.53, 55.300000",
        "0.005,     1000,   0.01, 10.000000",
        "0.001,     1000,   0.00, 0.000000",
        "1.999,     1,      2.00, 2.000000",
        "9.20,      197.51, 9.20, 1817.092000"
    })
    void el_precio_unitario_se_redondea_al_centavo_y_el_total_conserva_6_decimales(
            BigDecimal precio, BigDecimal cantidad, BigDecimal pu, BigDecimal total) {
        RubroConPrecio r =
                Motor.consolidar(versionUnRubro(precio, cantidad)).rubros().get(0);
        assertEquals(pu, r.precioUnitario());
        assertEquals(total, r.precioTotal());
    }

    @Test
    void agregacion_capitulo_y_totalGeneral_suman_pt_scale6_consistentemente() {
        // Construye 3 rubros con CT stubs que producen precios unitarios con residuo.
        // Cada PU: 2 decimales HALF_UP. Cada PT: scale 6 HALF_UP. Capítulo y totalGeneral
        // agregan los mismos PT a scale 6 (sin recomputar).
        BigDecimal puA = new BigDecimal("5.5352325"); // → 5.54
        BigDecimal puB = new BigDecimal("1.999"); // → 2.00
        BigDecimal puC = new BigDecimal("0.001"); // → 0.00
        BigDecimal cantA = new BigDecimal("10"); // 10 × 5.54 = 55.400000
        BigDecimal cantB = BigDecimal.ONE; // 1 × 2.00 = 2.000000
        BigDecimal cantC = new BigDecimal("1000"); // 1000 × 0.00 = 0.00 → 0.000000

        FilaSnapshot fA = new FilaSnapshot(SeccionTipo.MATERIAL, false, BigDecimal.ONE, null, puA, null);
        FilaSnapshot fB = new FilaSnapshot(SeccionTipo.MATERIAL, false, BigDecimal.ONE, null, puB, null);
        FilaSnapshot fC = new FilaSnapshot(SeccionTipo.MATERIAL, false, BigDecimal.ONE, null, puC, null);

        ApuSnapshot apuA = new ApuSnapshot("A", null, List.of(fA));
        ApuSnapshot apuB = new ApuSnapshot("B", null, List.of(fB));
        ApuSnapshot apuC = new ApuSnapshot("C", null, List.of(fC));

        RubroSnapshot rA = new RubroSnapshot("R-A", cantA, apuA);
        RubroSnapshot rB = new RubroSnapshot("R-B", cantB, apuB);
        RubroSnapshot rC = new RubroSnapshot("R-C", cantC, apuC);

        CapituloSnapshot cap =
                new CapituloSnapshot("1", "Cap agreg", 1, List.of(), new ArrayList<>(List.of(rA, rB, rC)));
        ParametrosCalculo params = new ParametrosCalculo(HM, ZERO);
        VersionSnapshot v = new VersionSnapshot(params, List.of(cap), null);

        VersionCalculada result = Motor.consolidar(v);

        // capítulo total = Σ PT scale 6 = 55.400000 + 2.000000 + 0.000000 = 57.400000
        BigDecimal esperadoCap = new BigDecimal("57.400000");
        assertEquals(
                0,
                esperadoCap.compareTo(result.capitulos().get(0).total()),
                "capituloTotal (scale 6) = Σ PT scale 6, expected=" + esperadoCap + " got="
                        + result.capitulos().get(0).total());
        assertEquals(
                6,
                result.capitulos().get(0).total().scale(),
                "capituloTotal scale == 6, got "
                        + result.capitulos().get(0).total().scale());

        // totalGeneral — display/assertion canónico a 2 dp HALF_UP = 57.40
        // El agregado interno se conserva a scale 6; la presentación canónica se
        // verifica vía setScale(2, HALF_UP) sin truncar el agregado.
        BigDecimal esperado2dp = new BigDecimal("57.40");
        assertEquals(
                0,
                esperado2dp.compareTo(result.totalGeneral().setScale(2, java.math.RoundingMode.HALF_UP)),
                "totalGeneral canonical 2dp HALF_UP = 57.40, got " + result.totalGeneral());
    }
}
