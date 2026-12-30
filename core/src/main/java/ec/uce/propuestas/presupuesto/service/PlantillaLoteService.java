package ec.uce.propuestas.presupuesto.service;

import ec.uce.propuestas.apu.entity.Apu;
import ec.uce.propuestas.apu.repository.ApuRepository;
import ec.uce.propuestas.apu.service.ApuCalculoService;
import ec.uce.propuestas.apu.service.ApuCrudService;
import ec.uce.propuestas.common.ErrorPayload;
import ec.uce.propuestas.common.GlobalExceptionMapper;
import ec.uce.propuestas.common.LimitesNumericos;
import ec.uce.propuestas.common.ProblemaException;
import ec.uce.propuestas.common.UuidV7;
import ec.uce.propuestas.plantilla.dto.AdvertenciaPlantillaResponse;
import ec.uce.propuestas.plantilla.entity.PlantillaApu;
import ec.uce.propuestas.plantilla.repository.PlantillaApuRepository;
import ec.uce.propuestas.plantilla.service.AltaEnBloque;
import ec.uce.propuestas.plantilla.service.ApuDePlantilla;
import ec.uce.propuestas.plantilla.service.InsumosDelProyecto;
import ec.uce.propuestas.plantilla.service.PlantillaApuService;
import ec.uce.propuestas.plantilla.service.PlantillaApuService.FilasDePlantillaApu;
import ec.uce.propuestas.plantilla.service.ResolverInsumoPlantillaService;
import ec.uce.propuestas.presupuesto.dto.PlantillaLoteRequest;
import ec.uce.propuestas.presupuesto.dto.PlantillaLoteResponse;
import ec.uce.propuestas.presupuesto.entity.Capitulo;
import ec.uce.propuestas.presupuesto.entity.Presupuesto;
import ec.uce.propuestas.presupuesto.repository.CapituloRepository;
import ec.uce.propuestas.presupuesto.repository.PresupuestoRepository;
import ec.uce.propuestas.recalculo.Alcance;
import ec.uce.propuestas.recalculo.RecalculoService;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

@ApplicationScoped
public class PlantillaLoteService {

    private static final String FALLIDA = "plantilla-lote-fallida";

    @Inject
    PresupuestoRepository presupuestoRepository;

    @Inject
    ApuRepository apuRepository;

    @Inject
    CapituloRepository capituloRepository;

    @Inject
    PlantillaApuRepository plantillaApuRepository;

    @Inject
    PlantillaApuService plantillaService;

    @Inject
    ResolverInsumoPlantillaService resolverInsumo;

    @Inject
    AltaEnBloque altaEnBloque;

    @Inject
    ApuCrudService apuService;

    @Inject
    RubroService rubroService;

    @Inject
    RecalculoService recalculoService;

    @Inject
    ApuCalculoService apuCalculoService;

    @Transactional
    public PlantillaLoteResponse aplicar(UUID presupuestoPublicId, PlantillaLoteRequest req, Long callerUsuarioId) {
        if (req == null
                || req.plantillaIds() == null
                || req.plantillaIds().isEmpty()
                || req.plantillaIds().size() > 20) {
            throw ProblemaException.validacion("plantillaIds debe contener entre 1 y 20 elementos");
        }
        if (new HashSet<>(req.plantillaIds()).size() != req.plantillaIds().size()) {
            throw ProblemaException.validacion("plantillaIds no puede contener duplicados");
        }
        UUID capituloPublicId =
                req.capituloId() == null ? null : UuidV7.parse(req.capituloId().toString());
        Long proyectoId = apuRepository
                .proyectoDePresupuestoOwnerScope(presupuestoPublicId, callerUsuarioId)
                .orElseThrow(() -> ProblemaException.noEncontrado("Presupuesto no encontrado"));
        apuRepository.lockProyectoCi(proyectoId);
        Presupuesto presupuesto = presupuestoRepository
                .findByPublicIdOwnerScopeForUpdate(presupuestoPublicId, callerUsuarioId)
                .orElseThrow(() -> ProblemaException.noEncontrado("Presupuesto no encontrado"));
        Capitulo destino = resolverDestino(presupuesto.id, capituloPublicId, callerUsuarioId);
        Map<UUID, PlantillaApu> visibles =
                plantillaApuRepository
                        .listarVisibles(
                                req.plantillaIds().stream()
                                        .filter(Objects::nonNull)
                                        .toList(),
                                callerUsuarioId)
                        .stream()
                        .collect(Collectors.toMap(p -> p.publicId, Function.identity()));
        List<PlantillaApu> plantillas = new ArrayList<>();
        List<FilasDePlantillaApu> filas = new ArrayList<>();
        for (int i = 0; i < req.plantillaIds().size(); i++) {
            UUID id = req.plantillaIds().get(i);
            if (id == null) {
                throw ProblemaException.conDetalles(400, "validacion", "plantillaId inválido", Map.of("indice", i));
            }
            enPosicion(i, id, () -> {
                PlantillaApu plantilla = visibles.get(UuidV7.parse(id.toString()));
                if (plantilla == null) throw ProblemaException.noEncontrado("Plantilla no encontrada");
                plantillas.add(plantilla);
                filas.add(plantillaService.leerFilas(plantilla));
            });
        }

        // Todo se arma en memoria y se guarda junto: el número de consultas no depende de las filas (plan 055).
        List<String> codigos = apuService.siguientesCodigos(presupuesto.id, plantillas.size());
        List<ApuDePlantilla> nuevos = new ArrayList<>();
        List<Set<AdvertenciaPlantillaResponse>> advertencias = new ArrayList<>();
        InsumosDelProyecto insumos = resolverInsumo.leerInsumos(
                proyectoId,
                filas.stream().flatMap(FilasDePlantillaApu::referencias).toList());
        for (int i = 0; i < plantillas.size(); i++) {
            PlantillaApu plantilla = plantillas.get(i);
            Set<AdvertenciaPlantillaResponse> propias = new LinkedHashSet<>();
            InsumosDelProyecto disponibles = i == 0 ? insumos : insumos.paraLaSiguiente();
            String codigo = codigos.get(i);
            FilasDePlantillaApu origen = filas.get(i);
            enPosicion(
                    i,
                    plantilla.publicId,
                    () -> nuevos.add(plantillaService.armar(codigo, plantilla, origen, disponibles, propias)));
            advertencias.add(propias);
            insumos = disponibles;
        }
        List<Apu> apus = guardarYCalcular(presupuesto.id, destino, insumos, nuevos, plantillas);
        List<PlantillaLoteResponse.Resultado> resultados = new ArrayList<>();
        for (int i = 0; i < apus.size(); i++) {
            Apu apu = apus.get(i);
            PlantillaApu plantilla = plantillas.get(i);
            apuService.emitirCreacion(apu, callerUsuarioId);
            resultados.add(new PlantillaLoteResponse.Resultado(
                    plantilla.publicId, plantilla.nombre, apu.publicId, apu.codigo, List.copyOf(advertencias.get(i))));
        }
        recalculoService.recalcular(new Alcance.Version(presupuesto.id));
        return new PlantillaLoteResponse(rubroService.cargarArbol(presupuesto.id), resultados);
    }

    /**
     * Los APU del lote con su rubro y sus costos, que el recálculo de la versión no toca. Se guardan juntos: si
     * uno no cabe en la base, la posición solo se sabe cuando lo que se pasa es su costo.
     */
    private List<Apu> guardarYCalcular(
            Long presupuestoId,
            Capitulo destino,
            InsumosDelProyecto insumos,
            List<ApuDePlantilla> nuevos,
            List<PlantillaApu> plantillas) {
        List<String> codigos = nuevos.stream().map(ApuDePlantilla::codigo).toList();
        try {
            altaEnBloque.guardar(presupuestoId, insumos, nuevos);
            Map<String, Apu> creados =
                    apuRepository.find("presupuestoId = ?1 and codigo in ?2", presupuestoId, codigos).stream()
                            .collect(Collectors.toMap(a -> a.codigo, Function.identity()));
            List<Apu> apus = codigos.stream().map(creados::get).toList();
            rubroService.crearRubrosAppendOnlySinRecalculo(destino, apus);
            apuCalculoService.recalcularTodos(apus);
            for (int i = 0; i < apus.size(); i++) {
                if (apus.get(i).costoTotal.compareTo(LimitesNumericos.IMPORTE_LIMITE) >= 0) {
                    throw fallo(i, plantillas.get(i).publicId);
                }
            }
            apuRepository.flush();
            return apus;
        } catch (ProblemaException e) {
            throw e;
        } catch (RuntimeException e) {
            if (GlobalExceptionMapper.esOperacionSimultanea(e)) throw e;
            throw new ProblemaException(400, FALLIDA, "No se pudieron agregar las plantillas seleccionadas.");
        }
    }

    /** Un fallo dice en qué plantilla de la lista ocurrió. */
    private void enPosicion(int indice, UUID plantillaId, Runnable paso) {
        try {
            paso.run();
        } catch (ProblemaException e) {
            throw fallo(indice, plantillaId, e);
        } catch (RuntimeException e) {
            if (GlobalExceptionMapper.esOperacionSimultanea(e)) throw e;
            throw fallo(indice, plantillaId);
        }
    }

    private static ProblemaException fallo(int indice, UUID plantillaId) {
        return fallo(indice, plantillaId, 400, FALLIDA);
    }

    private static ProblemaException fallo(int indice, UUID plantillaId, ProblemaException causa) {
        Object entity = causa.getResponse().getEntity();
        String codigo = entity instanceof ErrorPayload p ? p.codigo() : FALLIDA;
        return fallo(indice, plantillaId, causa.getResponse().getStatus(), codigo);
    }

    private static ProblemaException fallo(int indice, UUID plantillaId, int status, String codigo) {
        return ProblemaException.conDetalles(
                status,
                codigo,
                "No se pudo agregar la plantilla seleccionada en la posición " + (indice + 1) + ".",
                Map.of("indice", indice, "plantillaId", plantillaId.toString()));
    }

    private Capitulo resolverDestino(Long presupuestoId, UUID capituloPublicId, Long callerUsuarioId) {
        if (capituloPublicId != null) {
            return capituloRepository
                    .findByPublicIdEnPresupuesto(capituloPublicId, presupuestoId)
                    .orElseThrow(() -> ProblemaException.noEncontrado("Capítulo no encontrado"));
        }
        Capitulo cursor = capituloRepository
                .ultimoHijo(presupuestoId, null)
                .orElseThrow(() ->
                        ProblemaException.conflicto("presupuesto-sin-capitulos", "El presupuesto no tiene capítulos"));
        while (true) {
            Capitulo siguiente =
                    capituloRepository.ultimoHijo(presupuestoId, cursor.id).orElse(null);
            if (siguiente == null) return cursor;
            cursor = siguiente;
        }
    }
}
