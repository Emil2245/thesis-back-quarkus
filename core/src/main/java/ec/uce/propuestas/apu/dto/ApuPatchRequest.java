package ec.uce.propuestas.apu.dto;

import jakarta.validation.constraints.Size;
import org.openapitools.jackson.nullable.JsonNullable;

public record ApuPatchRequest(
        @Size(max = 20, message = "El código no puede exceder 20 caracteres")
        JsonNullable<String> codigo,

        JsonNullable<String> descripcion,

        @Size(max = 10, message = "La unidad no puede exceder 10 caracteres")
        JsonNullable<String> unidad) {}
