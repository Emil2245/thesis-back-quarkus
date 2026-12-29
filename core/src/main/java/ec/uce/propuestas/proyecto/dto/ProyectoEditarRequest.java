package ec.uce.propuestas.proyecto.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import org.openapitools.jackson.nullable.JsonNullable;

/**
 * Sin {@code fechaInicio} no se toca; con {@code null} se borra. Sin {@code estado} tampoco se toca, pero no admite
 * {@code null}. Es un texto para que un valor desconocido dé el error {@code validacion} (plan 064).
 */
public record ProyectoEditarRequest(
        @NotBlank String nombreProyecto,
        @Size(max = 50) String codigo,
        String descripcion,
        @Min(2000) @Max(2200) Short anio,
        JsonNullable<LocalDate> fechaInicio,
        @Min(1) Short plazoEjecucion,

        @Pattern(regexp = "(?i)SEMANA|MES|\\s*", message = "La unidad del plazo debe ser SEMANA o MES")
        String plazoUnidad,

        @NotBlank @Size(max = 200) String direccionInstitucional,
        @Size(max = 200) String subdireccionInstitucional,

        @NotNull(message = ProyectoEditarRequest.ESTADO_INVALIDO)
        @Pattern(regexp = "BORRADOR|EN_PROCESO|FINALIZADO", message = ProyectoEditarRequest.ESTADO_INVALIDO)
        JsonNullable<String> estado) {

    static final String ESTADO_INVALIDO = "El estado debe ser BORRADOR, EN_PROCESO o FINALIZADO";
}
