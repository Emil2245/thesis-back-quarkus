package ec.uce.propuestas.documentos.render;

import ec.uce.propuestas.documentos.contract.DocumentProjectionV1.Redondeo;
import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * Decimales con que se imprime cada importe del APU según la regla del proyecto (plan 048): los que
 * tiene el valor que entró en el cálculo. {@code null} = el paso no se redondea y se imprime con todos
 * sus decimales. Una suma sin redondeo propio tiene los decimales de lo que suma.
 */
record DecimalesApu(
        int minimo,
        Integer fila,
        Integer subtotal,
        Integer costoDirecto,
        Integer costoIndirecto,
        Integer costoTotal,
        Integer precioUnitario) {

    /** {@code minimo} es la precisión de pantalla. Sin regla (contrato anterior) todo se imprime con ella. */
    static DecimalesApu de(Redondeo regla, int minimo) {
        if (regla == null) return new DecimalesApu(minimo, minimo, minimo, minimo, minimo, minimo, minimo);
        Integer fila = alMenos(regla.costoFila(), minimo);
        Integer subtotal = regla.subtotales() == null ? fila : alMenos(regla.subtotales(), minimo);
        Integer directo = regla.costoDirecto() == null ? subtotal : alMenos(regla.costoDirecto(), minimo);
        Integer indirecto = alMenos(regla.costoIndirecto(), minimo);
        Integer total = directo == null || indirecto == null ? null : Integer.valueOf(Math.max(directo, indirecto));
        return new DecimalesApu(
                minimo, fila, subtotal, directo, indirecto, total, alMenos(regla.precioUnitario(), minimo));
    }

    private static Integer alMenos(Integer decimales, int minimo) {
        return decimales == null ? null : Integer.valueOf(Math.max(decimales, minimo));
    }

    String texto(BigDecimal valor, Integer decimales) {
        if (valor == null) return "";
        return decimales == null
                ? NumeroImpreso.completo(valor, minimo)
                : valor.setScale(decimales, RoundingMode.HALF_UP).toPlainString();
    }

    String formatoExcel(Integer decimales) {
        if (decimales == null) return NumeroImpreso.formatoExcel(minimo);
        return decimales == 0 ? "0" : "0." + "0".repeat(decimales);
    }
}
