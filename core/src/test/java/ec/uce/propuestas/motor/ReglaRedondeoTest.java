package ec.uce.propuestas.motor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.HashSet;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** Regla de redondeo configurable (plan 048): cada punto por separado y cada perfil con su cuenta. */
class ReglaRedondeoTest {

    private static final BigDecimal HM = d("0.05");
    private static final BigDecimal CI = d("0.127998");
    private static final BigDecimal CUARTO = d("0.25");

    /**
     * APU de ejemplo. Sin ningún redondeo intermedio da:
     *
     * <pre>
     * equipo      2 × 3.212 = 6.424;  6.424 × 0.684 = 4.394016
     * mano obra   1 × 4.094 = 4.094;  4.094 × 0.507 = 2.075658       N = 2.075658
     * herramienta 0.05 × 2.075658 = 0.1037829                        M = 4.4977989
     * material    2.412 × 5.617 = 13.548204                          O = 13.548204
     * transporte  2 × 0.817 = 1.634                                  P = 1.634
     * CD = 21.7556609;  CI = 21.7556609 × 0.127998 = 2.7846810838782;  CT = 24.5403419838782
     * </pre>
     */
    private static final ApuSnapshot APU = new ApuSnapshot(
            "E1",
            null,
            List.of(
                    new FilaSnapshot(SeccionTipo.EQUIPO, true, d("5"), null, null, null),
                    new FilaSnapshot(SeccionTipo.EQUIPO, false, d("2"), d("0.684"), d("3.212"), null),
                    new FilaSnapshot(SeccionTipo.MANO_OBRA, false, d("1"), d("0.507"), d("4.094"), null),
                    new FilaSnapshot(SeccionTipo.MATERIAL, false, d("2.412"), null, d("5.617"), null),
                    new FilaSnapshot(SeccionTipo.TRANSPORTE, false, d("2"), null, d("0.817"), null)));

    private static final BigDecimal CANTIDAD = d("39.3");

    /** Solo el precio final: el precio a 2 es obligatorio y ningún otro punto interviene. */
    private static final ReglaRedondeo SOLO_PRECIO = new ReglaRedondeo(null, null, null, null, null, 2, null);

    // ---------------------------------------------------------------- perfiles

    /**
     * Las cuentas (HM = 5 % de N, CI = 12.7998 % del CD, renglón = 39.3 × precio):
     *
     * <pre>
     * CADA_COSTO_A_2   filas 4.39, 2.08, 13.55, 1.63; HM 0.05 × 2.08 = 0.104 → 0.10; CD 21.75;
     *                  CI 21.75 × 0.127998 = 2.7839565 → 2.78; precio 24.53; 39.3 × 24.53 = 964.029
     * COSTO_HORA_...   horas 6.424 → 6.42 y 4.094 → 4.09; filas 6.42 × 0.684 = 4.39128 → 4.39 y
     *                  4.09 × 0.507 = 2.07363 → 2.07; HM 0.1035 → 0.10; CD 21.74;
     *                  CI 2.78267652 → 2.78; precio 24.52; 39.3 × 24.52 = 963.636 → 963.64
     * FILAS_A_4        filas 4.3940, 2.0757, 13.5482, 1.6340; HM 0.103785 → 0.1038;
     *                  suma 21.7557 → CD 21.76; CI 2.78523648 → 2.79; precio 24.55; 964.815
     * SOLO_PRECIO_...  CT 24.5403419838782 → 24.54; 39.3 × 24.54 = 964.422
     * ESCALONADO_...   N 2.0757; HM 0.05 × 2.0757 = 0.103785; M 4.394016 + 0.103785 = 4.497801 → 4.4978;
     *                  O 13.5482; P 1.6340; suma 21.7557 → CD 21.756; CI 2.784724488 → 2.785;
     *                  CT 24.541 → 24.54; 964.422
     * PRECIO_A_5       filas como el primero, CD 21.75; CI 2.7839565 exacto; CT 24.5339565 → 24.53396;
     *                  39.3 × 24.53396 = 964.184628
     * </pre>
     */
    @ParameterizedTest
    @CsvSource({
        "CADA_COSTO_A_2,              21.75,      2.78,            24.53,            24.53,    964.029000",
        "COSTO_HORA_Y_CADA_COSTO_A_2, 21.74,      2.78,            24.52,            24.52,    963.640000",
        "FILAS_A_4,                   21.76,      2.79,            24.55,            24.55,    964.815000",
        "SOLO_PRECIO_FINAL,           21.7556609, 2.7846810838782, 24.5403419838782, 24.54,    964.422000",
        "ESCALONADO_4_3_2,            21.756,     2.785,           24.541,           24.54,    964.422000",
        "PRECIO_A_5,                  21.75,      2.7839565,       24.5339565,       24.53396, 964.184628"
    })
    void cada_perfil_da_su_cuenta_a_mano(
            PerfilRedondeo perfil, BigDecimal cd, BigDecimal ci, BigDecimal ct, BigDecimal pu, BigDecimal renglon) {
        ApuCalculado apu = calcular(perfil.regla());

        igual(cd, apu.costoDirecto());
        igual(ci, apu.costoIndirecto());
        igual(ct, apu.costoTotal());
        assertEquals(pu, apu.precioUnitario(), "el precio lleva exactamente los decimales de la regla");

        VersionCalculada version = consolidar(perfil.regla());
        assertEquals(pu, version.rubros().getFirst().precioUnitario(), "mismo precio en el APU y en el rubro");
        assertEquals(renglon, version.rubros().getFirst().precioTotal());
        assertEquals(renglon, version.totalGeneral());
    }

    @Test
    void el_catalogo_no_repite_reglas_y_deduce_el_nombre() {
        var reglas = new HashSet<ReglaRedondeo>();
        for (PerfilRedondeo perfil : PerfilRedondeo.values()) {
            reglas.add(perfil.regla());
            assertEquals(perfil.name(), PerfilRedondeo.de(perfil.regla()));
        }
        assertEquals(PerfilRedondeo.values().length, reglas.size());
        assertEquals("PERSONALIZADO", PerfilRedondeo.de(new ReglaRedondeo(3, 3, 3, 3, 3, 3, 3)));
    }

    @Test
    void sin_indicar_regla_se_usa_cada_costo_a_2() {
        assertEquals(PerfilRedondeo.CADA_COSTO_A_2.regla(), new ParametrosCalculo(HM, CI).regla());
    }

    // ---------------------------------------------------------- cada punto

    @Test
    void costo_hora_se_cierra_antes_de_multiplicar_por_el_rendimiento() {
        ApuCalculado apu = calcular(new ReglaRedondeo(2, null, null, null, null, 2, null));
        igual(d("6.42"), fila(apu, SeccionTipo.EQUIPO).costoHora());
        igual(d("4.39128"), fila(apu, SeccionTipo.EQUIPO).costoFila()); // 6.42 × 0.684, no 6.424 × 0.684
        igual(d("2.07363"), apu.subtotalN()); // 4.09 × 0.507
        igual(d("13.548204"), apu.subtotalO()); // materiales y transporte no tienen costo hora
    }

    @Test
    void fila_redondea_tambien_la_herramienta_menor() {
        ApuCalculado apu = calcular(new ReglaRedondeo(null, 3, null, null, null, 2, null));
        assertEquals(d("4.394"), fila(apu, SeccionTipo.EQUIPO).costoFila());
        assertEquals(d("2.076"), apu.subtotalN());
        assertEquals(d("0.104"), apu.costoHm()); // 0.05 × 2.076 = 0.1038
        assertEquals(d("13.548"), apu.subtotalO());
        assertEquals(d("1.634"), apu.subtotalP());
        assertEquals(d("21.756"), apu.costoDirecto()); // 4.498 + 2.076 + 13.548 + 1.634
    }

    @Test
    void subtotales_se_cierran_y_la_herramienta_menor_parte_del_n_ya_redondeado() {
        ApuCalculado apu = calcular(new ReglaRedondeo(null, null, 2, null, null, 2, null));
        igual(d("4.394016"), fila(apu, SeccionTipo.EQUIPO).costoFila());
        assertEquals(d("2.08"), apu.subtotalN());
        igual(d("0.104"), apu.costoHm()); // 0.05 × 2.08, no 0.05 × 2.075658
        assertEquals(d("4.50"), apu.subtotalM()); // 4.394016 + 0.104 = 4.498016
        assertEquals(d("13.55"), apu.subtotalO());
        assertEquals(d("1.63"), apu.subtotalP());
        assertEquals(d("21.76"), apu.costoDirecto());
    }

    @Test
    void costo_directo_redondeado_es_la_base_del_indirecto() {
        ApuCalculado apu = calcular(new ReglaRedondeo(null, null, null, 2, null, 2, null));
        assertEquals(d("21.76"), apu.costoDirecto());
        igual(d("2.78523648"), apu.costoIndirecto()); // 21.76 × 0.127998
        igual(d("24.54523648"), apu.costoTotal());
        assertEquals(d("24.55"), apu.precioUnitario());
    }

    @Test
    void costo_indirecto_se_redondea_solo() {
        ApuCalculado apu = calcular(new ReglaRedondeo(null, null, null, null, 4, 2, null));
        igual(d("21.7556609"), apu.costoDirecto());
        assertEquals(d("2.7847"), apu.costoIndirecto());
        igual(d("24.5403609"), apu.costoTotal());
    }

    @ParameterizedTest
    @CsvSource({"2, 24.54", "3, 24.540", "4, 24.5403", "5, 24.54034"})
    void precio_unitario_lleva_los_decimales_pedidos(int decimales, BigDecimal esperado) {
        ApuCalculado apu = calcular(new ReglaRedondeo(null, null, null, null, null, decimales, null));
        igual(d("24.5403419838782"), apu.costoTotal());
        assertEquals(esperado, apu.precioUnitario());
    }

    @Test
    void renglon_redondeado_se_suma_ya_redondeado() {
        BigDecimal exacto = consolidar(new ReglaRedondeo(null, 2, null, null, 2, 2, null), CANTIDAD, CANTIDAD)
                .totalGeneral();
        BigDecimal cerrado = consolidar(new ReglaRedondeo(null, 2, null, null, 2, 2, 2), CANTIDAD, CANTIDAD)
                .totalGeneral();
        assertEquals(d("1928.058000"), exacto); // 2 × 964.029
        assertEquals(d("1928.060000"), cerrado); // 2 × 964.03
    }

    @Test
    void el_precio_sale_del_costo_exacto_y_no_del_guardado_a_6_decimales() {
        // A 6 decimales el costo sería 10.005000 y el precio, 10.01.
        ApuSnapshot apu = new ApuSnapshot(
                "E2",
                BigDecimal.ZERO,
                List.of(new FilaSnapshot(SeccionTipo.MATERIAL, false, BigDecimal.ONE, null, d("10.0049999996"), null)));
        assertEquals(
                d("10.00"),
                Motor.calcularApu(apu, new ParametrosCalculo(HM, CI, SOLO_PRECIO))
                        .precioUnitario());
    }

    // -------------------------------------------------------------- empates

    @ParameterizedTest
    @CsvSource({
        "15.4250,  15.43, 15.42", // 5 exacto y cifra anterior par: aquí se separan
        "1.455,    1.46,  1.46", // cifra anterior impar: los dos suben
        "15.42501, 15.43, 15.43", // no es un empate
        "15.4249,  15.42, 15.42"
    })
    void el_modo_de_empate_solo_decide_un_5_exacto(BigDecimal valor, BigDecimal arriba, BigDecimal alPar) {
        assertEquals(arriba, SOLO_PRECIO.redondear(valor, 2));
        assertEquals(alPar, SOLO_PRECIO.conEmpates(RoundingMode.HALF_EVEN).redondear(valor, 2));
    }

    /**
     * Cada cuenta da 0.125 en un punto distinto: 0.13 hacia arriba, 0.12 al par.
     *
     * <pre>
     * costo hora   1 × 0.125
     * fila         1 × 0.25 × 0.5;  herramienta menor 0.05 × 2.5
     * subtotales y costo directo    material de 0.125
     * indirecto    0.5 × 0.25
     * </pre>
     */
    @ParameterizedTest
    @CsvSource({"HALF_UP, 0.13", "HALF_EVEN, 0.12"})
    void el_modo_de_empate_vale_en_todos_los_puntos(RoundingMode modo, BigDecimal esperado) {
        var hora = manoObra(new ReglaRedondeo(2, null, null, null, null, 5, null, modo), "0.125", "1");
        igual(esperado, fila(hora, SeccionTipo.MANO_OBRA).costoFila());
        var fila = manoObra(new ReglaRedondeo(null, 2, null, null, null, 5, null, modo), "0.25", "0.5");
        assertEquals(esperado, fila(fila, SeccionTipo.MANO_OBRA).costoFila());
        var hm = manoObra(new ReglaRedondeo(null, 2, null, null, null, 5, null, modo), "2.5", "1");
        assertEquals(esperado, hm.costoHm());
        var subtotal = material(new ReglaRedondeo(null, null, 2, null, null, 5, null, modo), "0.125");
        assertEquals(esperado, subtotal.subtotalO());
        var directo = material(new ReglaRedondeo(null, null, null, 2, null, 5, null, modo), "0.125");
        assertEquals(esperado, directo.costoDirecto());
        var indirecto = material(new ReglaRedondeo(null, null, null, null, 2, 5, null, modo), "0.5");
        assertEquals(esperado, indirecto.costoIndirecto());
    }

    /** Material 12.34 y CI 25 %: costo 15.425. 0.5 × 15.43 = 7.715; 0.5 × 15.42 = 7.71; 0.25 × 15.42 = 3.855. */
    @ParameterizedTest
    @CsvSource({
        "HALF_UP,   0.5,  15.43, 7.720000",
        "HALF_EVEN, 0.5,  15.42, 7.710000",
        "HALF_EVEN, 0.25, 15.42, 3.860000"
    })
    void precio_y_renglon_siguen_el_modo_de_empate(
            RoundingMode modo, BigDecimal cantidad, BigDecimal precio, BigDecimal total) {
        var parametros = new ParametrosCalculo(HM, CUARTO, new ReglaRedondeo(null, null, null, null, null, 2, 2, modo));
        var rubro = new RubroSnapshot("R", cantidad, apuMaterial("12.34"));
        var capitulo = new CapituloSnapshot("1", "Capítulo", 1, List.of(), List.of(rubro));
        var version = Motor.consolidar(new VersionSnapshot(parametros, List.of(capitulo), null));

        assertEquals(precio, version.rubros().getFirst().precioUnitario());
        assertEquals(total, version.totalGeneral());
    }

    @Test
    void el_modo_de_empate_no_cambia_el_perfil() {
        for (PerfilRedondeo perfil : PerfilRedondeo.values()) {
            assertEquals(RoundingMode.HALF_UP, perfil.regla().empates());
            assertEquals(perfil.name(), PerfilRedondeo.de(perfil.regla().conEmpates(RoundingMode.HALF_EVEN)));
        }
    }

    @Test
    void solo_admite_los_dos_modos_de_empate() {
        assertThrows(IllegalArgumentException.class, () -> SOLO_PRECIO.conEmpates(RoundingMode.DOWN));
        assertThrows(IllegalArgumentException.class, () -> SOLO_PRECIO.conEmpates(null));
    }

    // -------------------------------------------------------------- límites

    @ParameterizedTest
    @ValueSource(ints = {-1, 0, 1, 6})
    void solo_admite_de_2_a_5_decimales(int decimales) {
        assertThrows(
                IllegalArgumentException.class, () -> new ReglaRedondeo(decimales, null, null, null, null, 2, null));
        assertThrows(
                IllegalArgumentException.class, () -> new ReglaRedondeo(null, null, null, null, null, decimales, null));
    }

    @Test
    void el_precio_unitario_es_obligatorio() {
        assertThrows(IllegalArgumentException.class, () -> new ReglaRedondeo(null, 2, null, null, 2, null, null));
        assertNotEquals(SOLO_PRECIO, PerfilRedondeo.POR_DEFECTO.regla());
    }

    // -------------------------------------------------------------- apoyo

    private static ApuCalculado manoObra(ReglaRedondeo regla, String jornal, String rendimiento) {
        var filas = List.of(
                new FilaSnapshot(SeccionTipo.EQUIPO, true, d("5"), null, null, null),
                new FilaSnapshot(SeccionTipo.MANO_OBRA, false, d("1"), d(rendimiento), d(jornal), null));
        return Motor.calcularApu(new ApuSnapshot("E3", null, filas), new ParametrosCalculo(HM, CI, regla));
    }

    private static ApuCalculado material(ReglaRedondeo regla, String precio) {
        return Motor.calcularApu(apuMaterial(precio), new ParametrosCalculo(HM, CUARTO, regla));
    }

    private static ApuSnapshot apuMaterial(String precio) {
        return new ApuSnapshot(
                "E4", null, List.of(new FilaSnapshot(SeccionTipo.MATERIAL, false, d("1"), null, d(precio), null)));
    }

    private static ApuCalculado calcular(ReglaRedondeo regla) {
        return Motor.calcularApu(APU, new ParametrosCalculo(HM, CI, regla));
    }

    private static VersionCalculada consolidar(ReglaRedondeo regla, BigDecimal... cantidades) {
        BigDecimal[] cs = cantidades.length == 0 ? new BigDecimal[] {CANTIDAD} : cantidades;
        var rubros = new java.util.ArrayList<RubroSnapshot>();
        for (int i = 0; i < cs.length; i++) rubros.add(new RubroSnapshot("R" + i, cs[i], APU));
        var capitulo = new CapituloSnapshot("1", "Capítulo", 1, List.of(), rubros);
        return Motor.consolidar(new VersionSnapshot(new ParametrosCalculo(HM, CI, regla), List.of(capitulo), null));
    }

    private static FilaCalculada fila(ApuCalculado apu, SeccionTipo tipo) {
        return apu.filas().stream()
                .filter(f -> f.seccion() == tipo && !f.esHerramientaMenor())
                .findFirst()
                .orElseThrow();
    }

    private static void igual(BigDecimal esperado, BigDecimal real) {
        assertEquals(0, esperado.compareTo(real), () -> "esperado " + esperado + ", real " + real);
    }

    private static BigDecimal d(String valor) {
        return new BigDecimal(valor);
    }
}
