package ec.uce.propuestas.motor.internal;

import ec.uce.propuestas.motor.FilaCalculada;
import ec.uce.propuestas.motor.FilaSnapshot;
import ec.uce.propuestas.motor.SeccionTipo;
import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * Package-private helper. Computes the cost for one row based on its section type.
 * Never exposed outside the motor internal package.
 *
 * <p>Regla de redondeo (plan 046): el costo de cada fila se redondea a 2 decimales
 * {@code HALF_UP}, igual que en los APU publicados por la entidad. El producto se calcula exacto y
 * se redondea una sola vez; {@code costoHora} es informativo y no interviene en el redondeo.
 */
public final class CalculadorFila {

    private CalculadorFila() {}

    static final int SCALE = 6;
    /** Decimales de todo importe que se suma dentro del APU. */
    static final int ESCALA_COSTO = 2;

    /** Redondeo único de los importes del APU: 2 decimales, {@code HALF_UP}. */
    public static BigDecimal redondearCosto(BigDecimal exacto) {
        return exacto.setScale(ESCALA_COSTO, RoundingMode.HALF_UP);
    }

    /** EQUIPO row (not HM): costoHora = cantidad × tarifa; costoFila = cantidad × tarifa × rendimiento. */
    public static FilaCalculada calcularEquipo(FilaSnapshot f) {
        BigDecimal precio = effectivePrice(f);
        BigDecimal costoHora = f.cantidad().multiply(precio);
        BigDecimal costoFila = redondearCosto(costoHora.multiply(f.rendimiento()));
        return new FilaCalculada(
                SeccionTipo.EQUIPO,
                false,
                f.cantidad(),
                f.rendimiento(),
                precio,
                costoHora.setScale(SCALE, RoundingMode.HALF_UP),
                costoFila);
    }

    /** MANO_OBRA row: costoHora = cantidad × jornal; costoFila = cantidad × jornal × rendimiento. */
    public static FilaCalculada calcularManoObra(FilaSnapshot f) {
        BigDecimal precio = effectivePrice(f);
        BigDecimal costoHora = f.cantidad().multiply(precio);
        BigDecimal costoFila = redondearCosto(costoHora.multiply(f.rendimiento()));
        return new FilaCalculada(
                SeccionTipo.MANO_OBRA,
                false,
                f.cantidad(),
                f.rendimiento(),
                precio,
                costoHora.setScale(SCALE, RoundingMode.HALF_UP),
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
    public static FilaCalculada calcularMaterial(FilaSnapshot f) {
        BigDecimal precio = effectivePrice(f);
        BigDecimal costoFila = redondearCosto(f.cantidad().multiply(precio));
        return new FilaCalculada(SeccionTipo.MATERIAL, false, f.cantidad(), null, precio, null, costoFila);
    }

    /**
     * TRANSPORTE row: costoFila = cantidad × precio. No rendimiento multiplication.
     */
    public static FilaCalculada calcularTransporte(FilaSnapshot f) {
        BigDecimal precio = effectivePrice(f);
        BigDecimal costoFila = redondearCosto(f.cantidad().multiply(precio));
        return new FilaCalculada(SeccionTipo.TRANSPORTE, false, f.cantidad(), null, precio, null, costoFila);
    }

    /** COALESCE(overridePrecio, precioInsumo). */
    private static BigDecimal effectivePrice(FilaSnapshot f) {
        return f.overridePrecio() != null ? f.overridePrecio() : f.precioInsumo();
    }
}
