package ec.uce.propuestas.insumo.service;

import java.util.regex.Pattern;

/**
 * Código para copiar a un proyecto un insumo cuyo código ya usa otro distinto (plan 053): el original con
 * un número entre paréntesis, {@code EQ-0001 (2)}. No se confunde con los códigos de los catálogos, que
 * sí terminan en guion y número.
 */
public final class CodigoDerivado {

    /** {@code insumo.codigo VARCHAR(50)}. */
    private static final int LARGO_MAXIMO = 50;

    private static final Pattern SUFIJO = Pattern.compile(" \\(\\d+\\)$");

    private CodigoDerivado() {}

    /** El código sin el número añadido; igual al recibido si no lo tenía. */
    public static String raiz(String codigo) {
        return SUFIJO.matcher(codigo).replaceFirst("");
    }

    public static String derivar(String codigo, int numero) {
        String sufijo = " (" + numero + ")";
        String raiz = raiz(codigo);
        return raiz.substring(0, Math.min(raiz.length(), LARGO_MAXIMO - sufijo.length())) + sufijo;
    }
}
