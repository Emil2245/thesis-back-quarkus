package ec.uce.propuestas.motor;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * Con cuántos decimales se cierra cada paso del cálculo (plan 048), en el orden en que se aplican.
 *
 * <p>Cada punto es {@code null} (sin redondear) o de {@value #MINIMO} a {@value #MAXIMO} decimales,
 * y se redondea una sola vez: el siguiente parte del valor ya redondeado, y lo que no se redondea se
 * arrastra exacto. El precio unitario es obligatorio.
 *
 * <p>{@code empates} decide un 5 exacto al final, igual en todos los puntos: {@code HALF_UP}, hacia
 * arriba (15.425 → 15.43), o {@code HALF_EVEN}, al par (15.42).
 */
public record ReglaRedondeo(
        Integer costoHora, // cantidad × tarifa, en equipo y mano de obra
        Integer costoFila, // costo de cada fila y herramienta menor
        Integer subtotales, // M, N, O y P
        Integer costoDirecto,
        Integer costoIndirecto,
        Integer precioUnitario, // costo directo + costo indirecto
        Integer renglon, // cantidad × precio unitario
        RoundingMode empates) {

    public static final int MINIMO = 2;
    public static final int MAXIMO = 5;

    public ReglaRedondeo {
        validar(costoHora, "costoHora");
        validar(costoFila, "costoFila");
        validar(subtotales, "subtotales");
        validar(costoDirecto, "costoDirecto");
        validar(costoIndirecto, "costoIndirecto");
        validar(renglon, "renglon");
        if (precioUnitario == null) {
            throw new IllegalArgumentException("precioUnitario necesita un número de decimales");
        }
        validar(precioUnitario, "precioUnitario");
        if (empates != RoundingMode.HALF_UP && empates != RoundingMode.HALF_EVEN) {
            throw new IllegalArgumentException("empates admite HALF_UP o HALF_EVEN");
        }
    }

    /** Regla con los empates hacia arriba. */
    public ReglaRedondeo(
            Integer costoHora,
            Integer costoFila,
            Integer subtotales,
            Integer costoDirecto,
            Integer costoIndirecto,
            Integer precioUnitario,
            Integer renglon) {
        this(
                costoHora,
                costoFila,
                subtotales,
                costoDirecto,
                costoIndirecto,
                precioUnitario,
                renglon,
                RoundingMode.HALF_UP);
    }

    public ReglaRedondeo conEmpates(RoundingMode modo) {
        return new ReglaRedondeo(
                costoHora, costoFila, subtotales, costoDirecto, costoIndirecto, precioUnitario, renglon, modo);
    }

    private static void validar(Integer decimales, String punto) {
        if (decimales != null && (decimales < MINIMO || decimales > MAXIMO)) {
            throw new IllegalArgumentException(punto + " admite de " + MINIMO + " a " + MAXIMO + " decimales");
        }
    }

    /** Redondeo único del motor: {@code decimales} nulo devuelve el valor exacto. */
    public BigDecimal redondear(BigDecimal exacto, Integer decimales) {
        return decimales == null ? exacto : exacto.setScale(decimales, empates);
    }
}
