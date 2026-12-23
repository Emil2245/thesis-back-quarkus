package ec.uce.propuestas.common;

import java.math.BigDecimal;

/**
 * Evita escribir importes que no cambian (plan 054). La base devuelve 12.500000 y el motor da 12.50: valen
 * lo mismo, pero Hibernate los compara con {@code equals} y reescribiría casi todas las filas del proyecto.
 */
public final class ImporteGuardado {

    private ImporteGuardado() {}

    /** Devuelve el importe guardado si el nuevo vale lo mismo; si no, el nuevo. */
    public static BigDecimal conservar(BigDecimal guardado, BigDecimal nuevo) {
        return guardado != null && nuevo != null && guardado.compareTo(nuevo) == 0 ? guardado : nuevo;
    }
}
