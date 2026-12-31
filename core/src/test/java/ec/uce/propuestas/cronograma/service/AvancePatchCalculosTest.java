package ec.uce.propuestas.cronograma.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import ec.uce.propuestas.common.ProblemaException;
import ec.uce.propuestas.cronograma.service.AvancePatchCalculos.ResultadoMap;
import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * Plan 029 (P-34) — RED for {@link AvancePatchCalculos}. Cubre distribución
 * uniforme exacta, residual determinista, mover conservando suma, mover
 * fuera de rango y solapado, y redimensionar conservando la suma del
 * segmento.
 */
class AvancePatchCalculosTest {

    private static BigDecimal bd(String v) {
        return new BigDecimal(v);
    }

    private static Map<String, String> mapaPares(Object... pares) {
        Map<String, String> m = new LinkedHashMap<>();
        for (int i = 0; i < pares.length; i += 2) {
            m.put((String) pares[i], (String) pares[i + 1]);
        }
        return Map.copyOf(m);
    }

    // ──────────────────────────────────────────────────────────────────────
    // Distribución uniforme
    // ──────────────────────────────────────────────────────────────────────

    @Test
    void distribucion_uniforme_5_periodos_peso_100_constante() {
        Map<String, String> out =
                AvancePatchCalculos.distribucionUniforme(bd("100.00000000"), List.of(1, 2, 3, 4, 5), 5);
        for (int i = 1; i <= 5; i++) {
            assertEquals("20.00000000", out.get(Integer.toString(i)));
        }
    }

    @Test
    void distribucion_uniforme_3_periodos_peso_100_residuo_0() {
        // 100 / 3 = 33.33333333 → el residual +1 va al último (3) → 33.33333334
        Map<String, String> out = AvancePatchCalculos.distribucionUniforme(bd("100.00000000"), List.of(1, 2, 3), 12);
        assertEquals("33.33333333", out.get("1"));
        assertEquals("33.33333333", out.get("2"));
        assertEquals("33.33333334", out.get("3"));
    }

    @Test
    void distribucion_uniforme_trunca_la_base_y_reparte_el_resto_entre_los_ultimos() {
        // 10^8 / 6 = 16666666, resto 4
        Map<String, String> out =
                AvancePatchCalculos.distribucionUniforme(bd("1.00000000"), List.of(1, 2, 3, 4, 5, 6), 6);
        for (int i = 1; i <= 6; i++) {
            assertEquals(i <= 2 ? "0.16666666" : "0.16666667", out.get(Integer.toString(i)));
        }
    }

    @Test
    void distribucion_uniforme_ordena_periodos_y_deja_el_resto_en_los_ultimos() {
        Map<String, String> out =
                AvancePatchCalculos.distribucionUniforme(bd("1.00000000"), List.of(6, 1, 4, 2, 5, 3), 6);
        assertEquals("0.16666667", out.get("6"));
        assertEquals("0.16666666", out.get("1"));
    }

    @Test
    void distribucion_uniforme_peso_33_a_2_periodos_sin_residuo() {
        // 33 / 2 = 16.5 → 16.50000000 en cada período, sin residual.
        Map<String, String> out = AvancePatchCalculos.distribucionUniforme(bd("33.00000000"), List.of(1, 2), 12);
        assertEquals("16.50000000", out.get("1"));
        assertEquals("16.50000000", out.get("2"));
        // Σ exacta a escala 8
        BigDecimal suma = new BigDecimal(out.get("1")).add(new BigDecimal(out.get("2")));
        assertEquals(0, bd("33.00000000").compareTo(suma));
    }

    @Test
    void distribucion_uniforme_4_periodos_21_3_y_suma_exacta() {
        // 21.33330000 entre 4 = 5.333325, exacto con 8 decimales
        Map<String, String> out = AvancePatchCalculos.distribucionUniforme(bd("21.33330000"), List.of(1, 2, 3, 4), 10);
        assertEquals("5.33332500", out.get("1"));
        assertEquals("5.33332500", out.get("2"));
        assertEquals("5.33332500", out.get("3"));
        assertEquals("5.33332500", out.get("4"));
        BigDecimal suma = BigDecimal.ZERO;
        for (String v : out.values()) {
            suma = suma.add(new BigDecimal(v));
        }
        assertEquals(0, bd("21.33330000").compareTo(suma));
    }

    // ──────────────────────────────────────────────────────────────────────
    // Mover
    // ──────────────────────────────────────────────────────────────────────

    @Test
    void mover_segmento_2_4_a_5_7_conserva_valores_y_suma() {
        Map<String, String> actual =
                mapaPares("2", "2.00000000", "3", "3.00000000", "4", "4.00000000", "9", "1.00000000");
        ResultadoMap r = AvancePatchCalculos.mover(actual, 2, 4, 3, 10);
        assertEquals("1.00000000", r.mapa().get("9"));
        assertEquals("2.00000000", r.mapa().get("5"));
        assertEquals("3.00000000", r.mapa().get("6"));
        assertEquals("4.00000000", r.mapa().get("7"));
        // Las claves 2,3,4 ya no existen en el destino
        assertEquals(4, r.mapa().size());
    }

    @Test
    void mover_segmento_fuera_de_rango_devuelve_400_sin_mutacion() {
        Map<String, String> actual = mapaPares("1", "1.00000000", "5", "5.00000000");
        ProblemaException p =
                assertThrows(ProblemaException.class, () -> AvancePatchCalculos.mover(actual, 1, 1, 10, 10));
        assertEquals(400, p.getResponse().getStatus());
    }

    @Test
    void mover_segmento_requiere_maximo_actual_no_adyacente() {
        // Si hay clave adyacente activa, el rango no es máximo → 400
        Map<String, String> actual = mapaPares("1", "1.0", "2", "2.0", "3", "3.0");
        ProblemaException p =
                assertThrows(ProblemaException.class, () -> AvancePatchCalculos.mover(actual, 1, 2, 4, 10));
        assertEquals(400, p.getResponse().getStatus());
    }

    @Test
    void mover_segmento_colisiona_con_clave_fuera_del_segmento_devuelve_409() {
        Map<String, String> actual = mapaPares("1", "1.0", "2", "2.0", "5", "5.0");
        // Mover [1,2] +3 → caería sobre la clave 5 → 409 segmento-solapado
        AvanceSegmentoException ex =
                assertThrows(AvanceSegmentoException.class, () -> AvancePatchCalculos.mover(actual, 1, 2, 3, 10));
        assertEquals(409, ex.getResponse().getStatus());
        assertEquals(
                "segmento-solapado",
                ((ec.uce.propuestas.common.ErrorPayload) ex.getResponse().getEntity()).codigo());
    }

    // ──────────────────────────────────────────────────────────────────────
    // Redimensionar
    // ──────────────────────────────────────────────────────────────────────

    @Test
    void redimensionar_conserva_suma_del_segmento_y_redistribuye() {
        // Segmento [1,3] con 1+2+3=6. Destino [4,5]
        // → 3+3 y conserva suma exacta.
        Map<String, String> actual = mapaPares("1", "1.00000000", "2", "2.00000000", "3", "3.00000000");
        ResultadoMap r = AvancePatchCalculos.redimensionar(actual, 1, 3, 4, 5, 10);
        assertEquals("3.00000000", r.mapa().get("4"));
        assertEquals("3.00000000", r.mapa().get("5"));
        // Σ exacta
        BigDecimal suma =
                new BigDecimal(r.mapa().get("4")).add(new BigDecimal(r.mapa().get("5")));
        assertEquals(0, bd("6.00000000").compareTo(suma));
    }

    @Test
    void redimensionar_suma_no_entera_reparte_residual_al_ultimo_periodo() {
        // Segmento [1,2] suma 10.00000000 → destino [4,6]: 10/3 = 3 + residual 1 → 3.33333333+3.33333333+3.33333334
        Map<String, String> actual = mapaPares("1", "5.00000000", "2", "5.00000000");
        ResultadoMap r = AvancePatchCalculos.redimensionar(actual, 1, 2, 4, 6, 10);
        assertEquals("3.33333333", r.mapa().get("4"));
        assertEquals("3.33333333", r.mapa().get("5"));
        assertEquals("3.33333334", r.mapa().get("6"));
        // Σ exacta
        BigDecimal suma = BigDecimal.ZERO;
        for (String v : r.mapa().values()) {
            suma = suma.add(new BigDecimal(v));
        }
        assertEquals(0, bd("10.00000000").compareTo(suma));
    }

    @Test
    void redimensionar_usa_el_mismo_reparto_truncado() {
        Map<String, String> actual = mapaPares("1", "1.00000000");
        ResultadoMap r = AvancePatchCalculos.redimensionar(actual, 1, 1, 2, 7, 7);
        for (int i = 2; i <= 7; i++) {
            assertEquals(i <= 3 ? "0.16666666" : "0.16666667", r.mapa().get(Integer.toString(i)));
        }
    }

    @Test
    void redimensionar_solo_conserva_suma_del_segmento_no_del_peso_total() {
        // Actividad con peso total 10 → segmento [1] suma 1.0; destino [3,5].
        // Solo se redistribuye 1.0 entre 3 y 5 (no 10).
        Map<String, String> actual = mapaPares("1", "1.00000000");
        ResultadoMap r = AvancePatchCalculos.redimensionar(actual, 1, 1, 3, 5, 10);
        // 0.33333333, 0.33333333 y 0.33333334: suma 1
        assertEquals(3, r.mapa().size());
        BigDecimal suma = BigDecimal.ZERO;
        for (String v : r.mapa().values()) {
            suma = suma.add(new BigDecimal(v));
        }
        assertEquals(0, bd("1.00000000").compareTo(suma));
    }

    @Test
    void redimensionar_409_si_destino_solapa_con_claves_externas() {
        Map<String, String> actual = mapaPares("1", "1.0", "4", "5.0");
        AvanceSegmentoException ex = assertThrows(
                AvanceSegmentoException.class, () -> AvancePatchCalculos.redimensionar(actual, 1, 1, 3, 5, 10));
        assertEquals(409, ex.getResponse().getStatus());
    }

    @Test
    void redimensionar_rechaza_si_segmento_no_es_maximo() {
        Map<String, String> actual = mapaPares("1", "1.0", "2", "2.0", "3", "3.0");
        ProblemaException p =
                assertThrows(ProblemaException.class, () -> AvancePatchCalculos.redimensionar(actual, 1, 2, 4, 6, 10));
        assertEquals(400, p.getResponse().getStatus());
    }

    // ──────────────────────────────────────────────────────────────────────
    // Claves cero activas
    // ──────────────────────────────────────────────────────────────────────

    @Test
    void clave_cero_es_activa_y_participa_en_segmentos() {
        Map<String, String> actual = mapaPares("1", "1.00000000", "3", "0.00000000", "4", "4.00000000");
        // Mover [3,4] (incluye el cero como activo) por +1 → 4,5
        ResultadoMap r = AvancePatchCalculos.mover(actual, 3, 4, 1, 10);
        assertEquals("0.00000000", r.mapa().get("4"));
        assertEquals("4.00000000", r.mapa().get("5"));
        assertEquals(3, r.mapa().size());
    }

    // Plan 021 — reescalar

    @Test
    void reescalar_exacto_duplica_los_valores() {
        Map<String, String> r = AvancePatchCalculos.reescalar(
                mapaPares("1", "5.00000000", "2", "5.00000000"), bd("10.00000000"), bd("20.00000000"));
        assertEquals(mapaPares("1", "10.00000000", "2", "10.00000000"), r);
    }

    @Test
    void reescalar_con_residual_en_el_ultimo_periodo_no_cero() {
        Map<String, String> r = AvancePatchCalculos.reescalar(
                mapaPares("1", "1.00000000", "2", "1.00000000", "3", "1.00000000", "4", "0.00000000"),
                bd("3"),
                bd("1"));
        assertEquals(mapaPares("1", "0.33333333", "2", "0.33333333", "3", "0.33333334", "4", "0.00000000"), r);
    }

    @Test
    void reescalar_a_peso_cero_pone_ceros() {
        Map<String, String> r =
                AvancePatchCalculos.reescalar(mapaPares("1", "5.00000000", "2", "5.00000000"), bd("10"), bd("0"));
        assertEquals(mapaPares("1", "0.00000000", "2", "0.00000000"), r);
    }

    @Test
    void reescalar_desde_peso_cero_distribuye_uniforme_entre_las_claves() {
        Map<String, String> r =
                AvancePatchCalculos.reescalar(mapaPares("2", "0.00000000", "4", "0.00000000"), bd("0"), bd("10"));
        assertEquals(mapaPares("2", "5.00000000", "4", "5.00000000"), r);
    }

    @Test
    void reescalar_mapa_vacio_sigue_vacio() {
        assertEquals(Map.of(), AvancePatchCalculos.reescalar(Map.of(), bd("1"), bd("2")));
    }

    @Test
    void distribucion_por_defecto_cubre_todos_los_periodos_y_suma_el_peso() {
        Map<String, String> r = AvancePatchCalculos.distribucionPorDefecto(bd("10"), 3);
        assertEquals(3, r.size());
        assertEquals(
                0,
                r.values().stream()
                        .map(BigDecimal::new)
                        .reduce(BigDecimal.ZERO, BigDecimal::add)
                        .compareTo(bd("10")));
    }

    @Test
    void reescalar_mapa_parcial_sigue_parcial() {
        Map<String, String> r = AvancePatchCalculos.reescalar(
                mapaPares("1", "2.50000000", "2", "2.50000000"), bd("10.00000000"), bd("20.00000000"));
        assertEquals(mapaPares("1", "5.00000000", "2", "5.00000000"), r);
    }

    @Test
    void reescalar_mapa_completo_sigue_completo() {
        Map<String, String> r = AvancePatchCalculos.reescalar(
                mapaPares("1", "3.00000000", "2", "7.00000000"), bd("10.00000000"), bd("15.00000000"));
        assertEquals(
                0,
                r.values().stream()
                        .map(BigDecimal::new)
                        .reduce(BigDecimal.ZERO, BigDecimal::add)
                        .compareTo(bd("15")));
    }

    @Test
    void reescalar_parcial_con_residual_va_al_ultimo_no_cero() {
        // suma 2 de w=3 → w'=1: suma destino 0.66666667; cada 1 → 0.33333333, residual +0.00000001 al último no cero.
        Map<String, String> r = AvancePatchCalculos.reescalar(
                mapaPares("1", "1.00000000", "2", "1.00000000", "3", "0.00000000"), bd("3"), bd("1"));
        assertEquals(mapaPares("1", "0.33333333", "2", "0.33333334", "3", "0.00000000"), r);
    }

    // H-3.1 — ningún período negativo y suma exacta

    @Test
    void distribucion_por_defecto_de_un_peso_pequeno_no_deja_periodos_negativos() {
        // Peso de siete unidades en 12 meses: siete períodos con una unidad y cinco en cero.
        Map<String, String> r = AvancePatchCalculos.distribucionPorDefecto(bd("0.00000007"), 12);
        assertSinNegativosYSuma(r, "0.00000007");
        assertEquals("0.00000000", r.get("5"));
        assertEquals("0.00000001", r.get("6"));
        assertEquals("0.00000001", r.get("12"));
    }

    @Test
    void repartir_cualquier_peso_en_cualquier_numero_de_periodos_nunca_da_negativos() {
        for (int unidades = 1; unidades <= 130; unidades++) {
            BigDecimal peso = BigDecimal.valueOf(unidades, 8);
            for (int n : new int[] {1, 2, 3, 7, 12, 24, 52, 120, 520}) {
                assertSinNegativosYSuma(AvancePatchCalculos.distribucionPorDefecto(peso, n), peso.toPlainString());
                assertSinNegativosYSuma(
                        AvancePatchCalculos.redimensionar(Map.of("1", peso.toPlainString()), 1, 1, 1, n, n)
                                .mapa(),
                        peso.toPlainString());
            }
        }
    }

    @Test
    void reescalar_a_un_peso_pequeno_no_deja_periodos_negativos() {
        Map<String, String> mapa = AvancePatchCalculos.distribucionPorDefecto(bd("12.00000000"), 12);
        for (int unidades = 1; unidades <= 130; unidades++) {
            BigDecimal peso = BigDecimal.valueOf(unidades, 8);
            assertSinNegativosYSuma(AvancePatchCalculos.reescalar(mapa, bd("12.00000000"), peso), peso.toPlainString());
        }
    }

    @Test
    void reescalar_un_mapa_guardado_con_un_periodo_negativo_lo_corrige() {
        Map<String, String> r = AvancePatchCalculos.reescalar(
                mapaPares("1", "0.00030000", "2", "0.00030000", "3", "0.00030000", "4", "-0.00020000"),
                bd("0.00070000"),
                bd("0.00140000"));
        assertSinNegativosYSuma(r, "0.00140000");
        assertEquals(4, r.size());
    }

    /** H-04 — peso mínimo que pasa a ser todo el presupuesto, con el mayor avance que se puede escribir. */
    @Test
    void reescalar_y_redimensionar_no_desbordan() {
        Map<String, String> r = AvancePatchCalculos.reescalar(
                mapaPares("1", "999999.99999999", "2", "999999.99999999"), bd("0.00000001"), bd("100"));
        assertEquals("9999999999999900.00000000", r.get("1"));
        assertEquals("9999999999999900.00000000", r.get("2"));

        ResultadoMap uno = AvancePatchCalculos.redimensionar(r, 1, 2, 3, 3, 3);
        assertEquals(Map.of("3", "19999999999999800.00000000"), uno.mapa());
    }

    private static void assertSinNegativosYSuma(Map<String, String> mapa, String esperado) {
        BigDecimal suma = BigDecimal.ZERO;
        for (String v : mapa.values()) {
            assertTrue(new BigDecimal(v).signum() >= 0, () -> "período negativo en " + mapa);
            suma = suma.add(new BigDecimal(v));
        }
        assertEquals(0, bd(esperado).compareTo(suma), () -> "la suma no es " + esperado + " en " + mapa);
    }
}
