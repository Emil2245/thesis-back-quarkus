package ec.uce.propuestas.cronograma.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;

/**
 * Escala única de pesos y avances, en puntos porcentuales del proyecto (plan 047).
 *
 * <p>Con 8 decimales el error de un mes queda por debajo de una milésima de dólar en un presupuesto
 * de 400 000; con los 4 anteriores llegaba a 14 dólares.</p>
 */
public final class EscalaAvance {

    public static final int DECIMALES = 8;
    public static final BigDecimal CERO = BigDecimal.ZERO.setScale(DECIMALES);
    public static final BigDecimal CIEN = BigDecimal.valueOf(100).setScale(DECIMALES);

    private EscalaAvance() {}

    public static BigDecimal ajustar(BigDecimal valor) {
        return valor == null ? CERO : valor.setScale(DECIMALES, RoundingMode.HALF_UP);
    }

    /**
     * Inversión de cada período al centavo: el acumulado se redondea y el parcial es la diferencia
     * con el acumulado anterior, de modo que los meses impresos suman el total impreso.
     */
    public static List<BigDecimal> parcialesAlCentavo(List<BigDecimal> parciales) {
        List<BigDecimal> cerrados = new ArrayList<>(parciales.size());
        BigDecimal corrido = BigDecimal.ZERO;
        BigDecimal anterior = BigDecimal.ZERO;
        for (BigDecimal parcial : parciales) {
            corrido = corrido.add(parcial);
            BigDecimal redondeado = corrido.setScale(2, RoundingMode.HALF_UP);
            cerrados.add(redondeado.subtract(anterior).setScale(6));
            anterior = redondeado;
        }
        return cerrados;
    }
}
