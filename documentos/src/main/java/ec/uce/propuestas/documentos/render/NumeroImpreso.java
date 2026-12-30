package ec.uce.propuestas.documentos.render;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * Presentación de los números que el lector necesita para rehacer una operación del documento
 * (tarifa, costo hora, cantidad, precio total): se imprimen con todos sus decimales. Recortarlos hace
 * que la multiplicación o la suma impresa no dé el resultado impreso (plan 046).
 */
final class NumeroImpreso {

    /** Escala de persistencia de importes y cantidades. */
    private static final int MAXIMO = 6;

    private NumeroImpreso() {}

    /** Al menos {@code minimo} decimales; más solo si el valor los tiene. */
    static String completo(BigDecimal value, int minimo) {
        if (value == null) return "";
        BigDecimal exacto = value.setScale(Math.min(Math.max(value.scale(), 0), MAXIMO), RoundingMode.HALF_UP)
                .stripTrailingZeros();
        return (exacto.scale() < minimo ? exacto.setScale(minimo) : exacto).toPlainString();
    }

    /** Decimales mínimos de un importe que la regla del proyecto redondea; {@code null} = no lo redondea. */
    static int minimo(Integer decimalesRegla, int pantalla) {
        return decimalesRegla == null ? pantalla : Math.max(decimalesRegla, pantalla);
    }

    /** Un porcentaje guardado como fracción, solo con los decimales que tiene: 0.18 es «18 %». */
    static String porcentaje(BigDecimal fraccion, int maximo) {
        return fraccion == null ? "" : enCientos(fraccion, maximo).toPlainString() + " %";
    }

    /** Formato de Excel con que la fracción se lee igual que en {@link #porcentaje}. */
    static String formatoPorcentaje(BigDecimal fraccion, int maximo) {
        int decimales = enCientos(fraccion, maximo).scale();
        return (decimales == 0 ? "0" : "0." + "0".repeat(decimales)) + " %";
    }

    private static BigDecimal enCientos(BigDecimal fraccion, int maximo) {
        BigDecimal valor = fraccion.movePointRight(2)
                .setScale(maximo, RoundingMode.HALF_UP)
                .stripTrailingZeros();
        return valor.scale() < 0 ? valor.setScale(0) : valor;
    }

    /** Formato de Excel equivalente a {@link #completo}. */
    static String formatoExcel(int minimo) {
        String opcionales = "#".repeat(Math.max(0, MAXIMO - minimo));
        String decimales = "0".repeat(minimo) + opcionales;
        return decimales.isEmpty() ? "0" : "0." + decimales;
    }
}
