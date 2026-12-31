package ec.uce.propuestas.apu.dto;

import ec.uce.propuestas.common.LimitesNumericos;
import ec.uce.propuestas.common.ReglaPrecio;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.Digits;
import java.math.BigDecimal;
import org.openapitools.jackson.nullable.JsonNullable;

/**
 * PATCH de una fila. {@code precioOverride} presente = setea override; null = hereda.
 *
 * <p>Plan 014 T4 — {@code @Digits(integer=8, fraction=6)} valida la precisión
 * del override monetario; {@link ReglaPrecio#validarDecimales} limita a 2 los
 * decimales cuando el precio cambia. La restricción de la BD ({@code NUMERIC(14,6)}
 * ⇒ 8 dígitos enteros como máximo) limita el integer a 8; usar
 * {@code integer=12} aceptaría valores que la BD rechazaría.
 *
 * <p>{@code JsonNullable<BigDecimal>} preserva las semánticas omit/null/present.
 * La anotación se aplica al componente del record. La dependencia
 * {@code jackson-databind-nullable} registra un {@code ValueExtractor}
 * Jakarta marcado {@code @UnwrapByDefault}, por lo que Bean Validation
 * valida el {@link BigDecimal} presente sin alterar omit/null.
 *
 * <p>Plan 03 — {@code orden} (JsonNullable Integer) ejecuta un MOVE atómico
 * dentro de la misma sección: new < old incrementa los hermanos en [new, old);
 * new > old decrementa los hermanos en (old, new]; new == old es no-op.
 * El campo está acotado a {@code [1, count]} (count = filas actuales de la
 * sección). La fila HM acepta SOLO cambios de {@code orden}; cualquier otro
 * campo editable en HM devuelve 409 {@code fila-protegida}.
 */
public record ApuDetallePatchRequest(
        @DecimalMax(value = LimitesNumericos.CANTIDAD_MAX, message = LimitesNumericos.MENSAJE_CANTIDAD)
        JsonNullable<BigDecimal> cantidad,

        @DecimalMax(value = LimitesNumericos.RENDIMIENTO_MAX, message = LimitesNumericos.MENSAJE_RENDIMIENTO)
        JsonNullable<BigDecimal> rendimiento,

        @Digits(
                integer = ReglaPrecio.ENTEROS,
                fraction = ReglaPrecio.DECIMALES_GUARDADOS,
                message = ReglaPrecio.MENSAJE_DIGITOS)
        JsonNullable<BigDecimal> precioOverride,

        JsonNullable<Integer> orden) {}
