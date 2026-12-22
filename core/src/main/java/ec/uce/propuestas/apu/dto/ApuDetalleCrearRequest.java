package ec.uce.propuestas.apu.dto;

import ec.uce.propuestas.common.LimitesNumericos;
import ec.uce.propuestas.insumo.dto.UsarPrecio;
import ec.uce.propuestas.motor.SeccionTipo;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;
import java.util.UUID;

/**
 * Plan 07 — el {@code insumoId} es la identidad externa UUIDv7 del insumo
 * (columna {@code public_id}); nunca el {@code BIGINT} interno. La validación
 * de UUIDv7 la hace el resource antes de delegar al service; el service
 * resuelve UUID → BIGINT vía {@code findByPublicIdAndOwnerScope} y aplica la
 * semántica de "copia al usar" (N04 §A9).
 *
 * <p>{@code usarPrecio} solo hace falta si el proyecto ya tiene ese código con otro
 * precio; sin él, ese caso responde 409 {@code insumo-precio-distinto}.
 */
public record ApuDetalleCrearRequest(
        @NotNull SeccionTipo seccionTipo,
        @NotNull UUID insumoId,

        @NotNull
        @DecimalMin(value = "0.000001")
        @DecimalMax(value = LimitesNumericos.CANTIDAD_MAX, message = LimitesNumericos.MENSAJE_CANTIDAD)
        BigDecimal cantidad,

        @DecimalMin(value = "0.000001")
        @DecimalMax(value = LimitesNumericos.RENDIMIENTO_MAX, message = LimitesNumericos.MENSAJE_RENDIMIENTO)
        BigDecimal rendimiento,

        UsarPrecio usarPrecio) {

    public ApuDetalleCrearRequest(SeccionTipo seccionTipo, UUID insumoId, BigDecimal cantidad, BigDecimal rendimiento) {
        this(seccionTipo, insumoId, cantidad, rendimiento, null);
    }
}
