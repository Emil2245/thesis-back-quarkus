package ec.uce.propuestas.proyecto.dto;

import ec.uce.propuestas.common.ProblemaException;
import ec.uce.propuestas.motor.ReglaRedondeo;
import java.math.BigDecimal;
import java.math.RoundingMode;
import org.openapitools.jackson.nullable.JsonNullable;

/**
 * Regla de redondeo que envía el cliente (plan 048). Los siete puntos y {@code empates} son obligatorios: {@code null}
 * significa «sin redondear», y un punto omitido se rechaza para que un nombre mal escrito no cambie
 * los precios en silencio.
 */
public record ReglaRedondeoRequest(
        JsonNullable<BigDecimal> costoHora,
        JsonNullable<BigDecimal> costoFila,
        JsonNullable<BigDecimal> subtotales,
        JsonNullable<BigDecimal> costoDirecto,
        JsonNullable<BigDecimal> costoIndirecto,
        JsonNullable<BigDecimal> precioUnitario,
        JsonNullable<BigDecimal> renglon,
        String empates) {

    public ReglaRedondeo aRegla() {
        try {
            return new ReglaRedondeo(
                    decimales(costoHora, "costoHora"),
                    decimales(costoFila, "costoFila"),
                    decimales(subtotales, "subtotales"),
                    decimales(costoDirecto, "costoDirecto"),
                    decimales(costoIndirecto, "costoIndirecto"),
                    decimales(precioUnitario, "precioUnitario"),
                    decimales(renglon, "renglon"),
                    modo(empates));
        } catch (IllegalArgumentException e) {
            throw ProblemaException.validacion("reglaRedondeo: " + e.getMessage());
        }
    }

    private static RoundingMode modo(String empates) {
        if (empates == null) throw new IllegalArgumentException("falta empates (HALF_UP o HALF_EVEN)");
        try {
            return RoundingMode.valueOf(empates);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("empates admite HALF_UP o HALF_EVEN");
        }
    }

    private static Integer decimales(JsonNullable<BigDecimal> punto, String nombre) {
        if (punto == null || !punto.isPresent()) {
            throw new IllegalArgumentException("falta " + nombre + " (null = sin redondear)");
        }
        if (punto.get() == null) return null;
        try {
            return punto.get().intValueExact();
        } catch (ArithmeticException e) {
            throw new IllegalArgumentException(nombre + " debe ser un número entero de decimales");
        }
    }
}
