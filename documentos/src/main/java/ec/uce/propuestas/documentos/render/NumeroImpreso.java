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

    /** Formato de Excel equivalente a {@link #completo}. */
    static String formatoExcel(int minimo) {
        String opcionales = "#".repeat(Math.max(0, MAXIMO - minimo));
        String decimales = "0".repeat(minimo) + opcionales;
        return decimales.isEmpty() ? "0" : "0." + decimales;
    }
}
