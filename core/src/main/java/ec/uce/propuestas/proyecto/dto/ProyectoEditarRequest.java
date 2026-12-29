package ec.uce.propuestas.proyecto.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import org.openapitools.jackson.nullable.JsonNullable;

/** Sin {@code fechaInicio} no se toca; con {@code null} se borra. */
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
        @Size(max = 200) String subdireccionInstitucional) {}
