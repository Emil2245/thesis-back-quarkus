package ec.uce.propuestas.proyecto.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record ValorReferenciaRequest(
        @NotBlank(message = "El valor es obligatorio") @Size(max = 100)
        String valor,

        @NotBlank(message = "La descripción es obligatoria") String descripcion,

        @NotBlank(message = "La fuente es obligatoria") @Size(max = 200)
        String fuente) {}
