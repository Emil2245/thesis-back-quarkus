package ec.uce.propuestas.insumo.service;

import ec.uce.propuestas.common.dto.Page;
import ec.uce.propuestas.insumo.dto.InsumoBusquedaResponse;
import ec.uce.propuestas.insumo.entity.BaseInsumos;
import ec.uce.propuestas.insumo.entity.Insumo;
import ec.uce.propuestas.insumo.entity.TipoBase;
import ec.uce.propuestas.insumo.repository.BaseInsumosRepository;
import ec.uce.propuestas.insumo.repository.InsumoRepository;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Selector multi-fuente de insumos (P-16/P-21): une la base CENTRAL con la base
 * PROYECTO del proyecto en una sola lista paginada y filtrable.
 *
 * <p>Fuentes: sin filtros, CENTRAL + PROYECTO (combinada); {@code soloCentrales}, solo las
 * bases CENTRALES activas; {@code soloLocales}, solo la base PROYECTO. Las bases personales
 * no entran al selector: llegan al proyecto copiándolas (P-17).</p>
 */
@ApplicationScoped
public class InsumoCatalogoService {

    @Inject
    BaseInsumosRepository baseInsumosRepository;

    @Inject
    InsumoRepository insumoRepository;

    @Inject
    BaseInsumosService baseInsumosService;

    @Inject
    ResolverInsumoProyectoService resolverInsumoProyecto;

    public Page<InsumoBusquedaResponse> buscar(
            Long proyectoId, String q, boolean soloCentrales, boolean soloLocales, int pageIndex, int pageSize) {
        List<BaseInsumos> bases = new ArrayList<>();
        if (!soloLocales) {
            bases.addAll(baseInsumosRepository.listarCentralesActivas());
        }
        if (!soloCentrales && proyectoId != null) {
            bases.add(baseInsumosService.asegurarBaseProyecto(proyectoId));
        }
        if (bases.isEmpty()) {
            return Page.of(List.of(), 0, pageIndex, pageSize);
        }
        List<Long> baseIds = bases.stream().map(b -> b.id).toList();

        long corte = System.currentTimeMillis() - BaseInsumosService.DESACTUALIZADO_DAYS * 86400L * 1000;
        List<Insumo> pageItems = insumoRepository.listarDeBases(baseIds, q, pageIndex, pageSize);
        long total = insumoRepository.contarDeBases(baseIds, q);

        Map<Long, String> baseNombre = new HashMap<>();
        Map<Long, TipoBase> baseTipo = new HashMap<>();
        bases.forEach(b -> {
            baseNombre.put(b.id, b.nombre);
            baseTipo.put(b.id, b.tipo);
        });

        // Los centrales que el proyecto puede tener ya: por su enlace o por su código.
        List<Insumo> centrales = pageItems.stream()
                .filter(i -> baseTipo.get(i.baseId) == TipoBase.CENTRAL)
                .toList();
        Long baseProyecto = proyectoId == null || centrales.isEmpty()
                ? null
                : baseInsumosService.asegurarBaseProyecto(proyectoId).id;
        Set<Long> copiados = baseProyecto == null
                ? Set.of()
                : insumoRepository.centralesCopiados(
                        baseProyecto, centrales.stream().map(i -> i.id).toList());
        Set<String> codigos = baseProyecto == null
                ? Set.of()
                : insumoRepository
                        .buscarPorCodigos(
                                baseProyecto,
                                centrales.stream().map(i -> i.codigo).toList())
                        .keySet();

        List<InsumoBusquedaResponse> items = pageItems.stream()
                .map(i -> {
                    boolean esCentral = baseTipo.get(i.baseId) == TipoBase.CENTRAL;
                    return new InsumoBusquedaResponse(
                            i.publicId,
                            i.codigo,
                            i.tipo,
                            i.descripcion,
                            i.unidad,
                            i.precioUnitario,
                            i.updatedAt,
                            desactualizado(i, corte),
                            esCentral ? "CENTRAL" : "PROYECTO",
                            baseNombre.get(i.baseId),
                            esCentral && (copiados.contains(i.id) || codigos.contains(i.codigo))
                                    ? enProyecto(i, baseProyecto)
                                    : null);
                })
                .toList();

        return Page.of(items, total, pageIndex, pageSize);
    }

    /** Solo cuenta el mismo insumo: con ese código el proyecto puede tener otro (plan 053). */
    private InsumoBusquedaResponse.EnProyecto enProyecto(Insumo central, Long baseProyecto) {
        return resolverInsumoProyecto
                .yaEnProyecto(central, baseProyecto)
                .map(i -> new InsumoBusquedaResponse.EnProyecto(i.precioUnitario, i.unidad))
                .orElse(null);
    }

    private boolean desactualizado(Insumo i, long corte) {
        return i.updatedAt == null || i.updatedAt.toEpochMilli() < corte;
    }
}
