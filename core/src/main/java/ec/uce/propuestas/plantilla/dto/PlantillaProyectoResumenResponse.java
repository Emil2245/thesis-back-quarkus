package ec.uce.propuestas.plantilla.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import ec.uce.propuestas.plantilla.entity.PlantillaApu;
import java.time.Instant;
import java.util.UUID;

/** Una plantilla de proyecto en la lista, sin su contenido: ese lo da {@code GET /plantillas-proyecto/{id}}. */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record PlantillaProyectoResumenResponse(
        UUID id, String nombre, PlantillaApu.Tipo tipo, String descripcion, Instant fechaCreacion) {}
