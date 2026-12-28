package ec.uce.propuestas.proyecto.ejemplo;

import ec.uce.propuestas.proyecto.dto.ProyectoResponse;

/**
 * El proyecto nuevo y qué pasó con sus precios. Al duplicar uno propio los dos números son 0.
 *
 * @param preciosActualizados insumos cuyo precio es ahora otro, el vigente en su base central
 * @param insumosSinBaseCentral insumos que conservan el precio del ejemplo porque no hay uno central que valga
 */
public record CopiaProyectoResponse(ProyectoResponse proyecto, int preciosActualizados, int insumosSinBaseCentral) {}
