package ec.uce.propuestas.common;

import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;
import java.math.BigDecimal;

/**
 * Porcentajes guardados en {@code NUMERIC(7,6)} (V032): al leerlos quedan con los decimales que
 * tienen, 4 como mínimo. Así 0.1800 sigue saliendo como 0.1800 en la API y en los documentos, y
 * 0.127998 sale completo.
 */
@Converter
public class PorcentajeConverter implements AttributeConverter<BigDecimal, BigDecimal> {

    public static final int DECIMALES = 6;
    private static final int MINIMO_VISIBLE = 4;

    @Override
    public BigDecimal convertToDatabaseColumn(BigDecimal valor) {
        return valor;
    }

    @Override
    public BigDecimal convertToEntityAttribute(BigDecimal guardado) {
        if (guardado == null) return null;
        BigDecimal justo = guardado.stripTrailingZeros();
        return justo.scale() < MINIMO_VISIBLE ? justo.setScale(MINIMO_VISIBLE) : justo;
    }

    /** Un sexto decimal es el máximo que cabe: más se perderían al guardar. */
    public static void validarDecimales(BigDecimal valor, String campo) {
        if (valor != null && valor.stripTrailingZeros().scale() > DECIMALES) {
            throw ProblemaException.validacion(campo + " admite hasta " + DECIMALES + " decimales");
        }
    }
}
