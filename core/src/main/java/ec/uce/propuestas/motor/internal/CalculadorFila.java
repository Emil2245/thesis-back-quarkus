package ec.uce.propuestas.motor.internal;

import ec.uce.propuestas.motor.FilaCalculada;
import ec.uce.propuestas.motor.FilaSnapshot;
import ec.uce.propuestas.motor.ReglaRedondeo;
import ec.uce.propuestas.motor.SeccionTipo;
import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * Package-private helper. Computes the cost for one row based on its section type.
 * Never exposed outside the motor internal package.
 *
 * <p>Redondeo (plan 048): {@code regla.costoHora()} cierra {@code cantidad × tarifa} antes de
 * multiplicar por el rendimiento y {@code regla.costoFila()} cierra el costo de la fila. Sin decimales
 * configurados, el producto sigue exacto.
 */
public final class CalculadorFila {

    private CalculadorFila() {}

    private static final int ESCALA_INFORMATIVA = 6;

    /** EQUIPO row (not HM): costoHora = cantidad × tarifa; costoFila = costoHora × rendimiento. */
    public static FilaCalculada calcularEquipo(FilaSnapshot f, ReglaRedondeo regla) {
        return calcularPorHora(SeccionTipo.EQUIPO, f, regla);
    }

    /** MANO_OBRA row: costoHora = cantidad × jornal; costoFila = costoHora × rendimiento. */
    public static FilaCalculada calcularManoObra(FilaSnapshot f, ReglaRedondeo regla) {
        return calcularPorHora(SeccionTipo.MANO_OBRA, f, regla);
    }

    private static FilaCalculada calcularPorHora(SeccionTipo seccion, FilaSnapshot f, ReglaRedondeo regla) {
        BigDecimal precio = effectivePrice(f);
        BigDecimal costoHora = regla.redondear(f.cantidad().multiply(precio), regla.costoHora());
        BigDecimal costoFila = regla.redondear(costoHora.multiply(f.rendimiento()), regla.costoFila());
        // El costo hora publicado es informativo (escala 6); la fila ya se calculó con el valor completo.
        return new FilaCalculada(
                seccion,
                false,
                f.cantidad(),
                f.rendimiento(),
                precio,
                costoHora.setScale(ESCALA_INFORMATIVA, RoundingMode.HALF_UP),
                costoFila);
    }

    /**
     * MATERIAL row: costoFila = cantidad × COALESCE(overridePrecio, precioInsumo).
     * No costoHora for materials.
     *
     * <p>No-links (Plan 014): {@code cdAuxiliar} (a reference to another APU)
     * is gone; the effective price is resolved strictly from
     * {@link FilaSnapshot#overridePrecio()} and {@link FilaSnapshot#precioInsumo()}.
     */
    public static FilaCalculada calcularMaterial(FilaSnapshot f, ReglaRedondeo regla) {
        BigDecimal precio = effectivePrice(f);
        BigDecimal costoFila = regla.redondear(f.cantidad().multiply(precio), regla.costoFila());
        return new FilaCalculada(SeccionTipo.MATERIAL, false, f.cantidad(), null, precio, null, costoFila);
    }

    /**
     * TRANSPORTE row: costoFila = cantidad × precio. No rendimiento multiplication.
     */
    public static FilaCalculada calcularTransporte(FilaSnapshot f, ReglaRedondeo regla) {
        BigDecimal precio = effectivePrice(f);
        BigDecimal costoFila = regla.redondear(f.cantidad().multiply(precio), regla.costoFila());
        return new FilaCalculada(SeccionTipo.TRANSPORTE, false, f.cantidad(), null, precio, null, costoFila);
    }

    /** COALESCE(overridePrecio, precioInsumo). */
    private static BigDecimal effectivePrice(FilaSnapshot f) {
        return f.overridePrecio() != null ? f.overridePrecio() : f.precioInsumo();
    }
}
