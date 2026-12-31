package ec.uce.propuestas.proyecto.dto;

import jakarta.validation.constraints.NotNull;

public record DisponibleParaCopiarRequest(@NotNull Boolean disponible) {}
