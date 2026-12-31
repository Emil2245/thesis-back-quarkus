package ec.uce.propuestas.plantilla.admin.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import ec.uce.propuestas.plantilla.dto.OrigenPlantillaResponse;
import ec.uce.propuestas.plantilla.entity.PlantillaApu;
import java.time.Instant;
import java.util.UUID;

/** Respuesta administrativa de una plantilla APU de sistema. */
public record PlantillaApuAdminResponse(
        UUID id,
        String nombre,
        PlantillaApu.Tipo tipo,
        Long usuarioId,
        String descripcionRubro,
        @JsonInclude(JsonInclude.Include.NON_NULL) OrigenPlantillaResponse origen,
        Instant fechaCreacion) {

    public static PlantillaApuAdminResponse from(PlantillaApu plantilla) {
        return new PlantillaApuAdminResponse(
                plantilla.publicId,
                plantilla.nombre,
                plantilla.tipo,
                null,
                plantilla.descripcionRubro,
                OrigenPlantillaResponse.de(plantilla),
                plantilla.createdAt);
    }
}
