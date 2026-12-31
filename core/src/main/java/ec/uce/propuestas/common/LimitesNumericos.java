package ec.uce.propuestas.common;

import java.math.BigDecimal;

/** Mayores valores que caben en las columnas {@code NUMERIC}; por encima se responde 400. */
public final class LimitesNumericos {

    /** {@code NUMERIC(12,6)}: cantidad de un rubro o de una fila de APU. */
    public static final String CANTIDAD_MAX = "999999.999999";

    /** {@code NUMERIC(10,6)}: rendimiento de una fila de APU. */
    public static final String RENDIMIENTO_MAX = "9999.999999";

    public static final String MENSAJE_CANTIDAD = "La cantidad no puede superar 999999.999999";
    public static final String MENSAJE_RENDIMIENTO = "El rendimiento no puede superar 9999.999999";

    /** {@code NUMERIC(14,6)}: importes calculados. Este ya no cabe. */
    public static final BigDecimal IMPORTE_LIMITE = new BigDecimal("100000000");

    public static final String MENSAJE_IMPORTE =
            "El resultado supera el máximo que admite el sistema (99999999.99). Revise las cantidades y los precios";

    /** Los que guardan las columnas de cantidades, rendimientos y porcentajes. */
    public static final int DECIMALES = 6;

    private LimitesNumericos() {}

    /** Con más decimales se calcularía con un valor y se guardaría otro. Los ceros a la derecha no cuentan. */
    public static void validarDecimales(BigDecimal valor, String campo) {
        if (valor != null && valor.stripTrailingZeros().scale() > DECIMALES) {
            throw ProblemaException.validacion(campo + " admite hasta " + DECIMALES + " decimales");
        }
    }
}
