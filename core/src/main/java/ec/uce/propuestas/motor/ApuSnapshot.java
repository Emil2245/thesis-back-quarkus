package ec.uce.propuestas.motor;

import java.math.BigDecimal;
import java.util.List;
import java.util.Objects;

/**
 * Immutable snapshot of one APU (Análisis de Precios Unitarios) as input to the motor.
 *
 * <p>No-links (Plan 014): this snapshot does <b>not</b> carry any
 * {@code esAuxiliar}/{@code cdAuxiliar} reference to another APU. Each APU is
 * an ordinary, independent price analysis. The per-APU {@code %CI} override
 * is carried as a nullable {@link BigDecimal} field: {@code null} means
 * "inherit the project default" ({@link ParametrosCalculo#porcentajeIndirectoDefault()}).
 * The per-APU minor-tools percentage (plan 046) works the same way: {@code null} means
 * "inherit {@link ParametrosCalculo#porcentajeHerramientaMenor()}".
 */
public record ApuSnapshot(
        String codigo,
        BigDecimal porcentajeIndirecto, // scale 4, per-APU override; null = inherit project default
        BigDecimal porcentajeHerramientaMenor, // scale 4, per-APU override; null = inherit project value
        List<FilaSnapshot> filas // in original workbook order
        ) {
    public ApuSnapshot {
        Objects.requireNonNull(codigo, "codigo must not be null");
        Objects.requireNonNull(filas, "filas must not be null");
        filas = List.copyOf(filas);
    }

    /** APU que hereda el porcentaje de herramienta menor del proyecto. */
    public ApuSnapshot(String codigo, BigDecimal porcentajeIndirecto, List<FilaSnapshot> filas) {
        this(codigo, porcentajeIndirecto, null, filas);
    }
}
