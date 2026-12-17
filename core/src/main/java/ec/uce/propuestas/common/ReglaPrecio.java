package ec.uce.propuestas.common;

import java.math.BigDecimal;

/**
 * Decimales de un precio escrito por el usuario: 2 como máximo, que son los del
 * mercado. La importación CSV conserva hasta 6; un precio guardado con más de 2
 * se acepta solo si vuelve igual en valor, para poder editar el resto sin redondearlo.
 */
public final class ReglaPrecio {

    public static final int ENTEROS = 8;
    public static final int DECIMALES = 2;

    /** Escala de {@code NUMERIC(14,6)}: la de los precios importados. */
    public static final int DECIMALES_GUARDADOS = 6;

    public static final String MENSAJE_DIGITOS = "El precio admite como máximo 8 dígitos enteros y 2 decimales";

    private ReglaPrecio() {}

    /** @param guardado precio vigente; {@code null} si no hay */
    public static void validarDecimales(BigDecimal nuevo, BigDecimal guardado) {
        if (nuevo.stripTrailingZeros().scale() <= DECIMALES) return;
        if (guardado != null && nuevo.compareTo(guardado) == 0) return;
        throw ProblemaException.validacion(
                "El precio admite como máximo 2 decimales, salvo que se conserve el valor ya guardado");
    }
}
