package ec.uce.propuestas.proyecto.ejemplo;

import java.util.UUID;

/**
 * Ficha de un proyecto de ejemplo: lo único que ve de él quien no es su dueño. No dice de quién es.
 *
 * @param totalGeneral total de la versión vigente, con 6 decimales
 * @param numeroApus APU de la versión vigente
 * @param duracion períodos del cronograma vigente; si no tiene cronograma, el plazo del proyecto
 * @param duracionUnidad {@code SEMANA} o {@code MES}; nula, como la duración, si el proyecto no tiene ninguna
 */
public record ProyectoEjemploResponse(
        UUID id,
        String nombreProyecto,
        String codigo,
        String descripcion,
        String totalGeneral,
        long numeroApus,
        long numeroVersiones,
        Integer duracion,
        String duracionUnidad) {}
