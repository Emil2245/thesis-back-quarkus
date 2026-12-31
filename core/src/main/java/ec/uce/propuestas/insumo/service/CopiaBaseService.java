package ec.uce.propuestas.insumo.service;

import ec.uce.propuestas.apu.repository.ApuRepository;
import ec.uce.propuestas.common.ProblemaException;
import ec.uce.propuestas.common.UuidV7;
import ec.uce.propuestas.insumo.dto.CopiaBaseResultadoResponse;
import ec.uce.propuestas.insumo.dto.CopiaBaseResultadoResponse.OtroCodigo;
import ec.uce.propuestas.insumo.dto.CopiarBaseRequest;
import ec.uce.propuestas.insumo.entity.BaseInsumos;
import ec.uce.propuestas.insumo.entity.Insumo;
import ec.uce.propuestas.insumo.entity.TipoBase;
import ec.uce.propuestas.insumo.repository.BaseInsumosRepository;
import ec.uce.propuestas.insumo.repository.InsumoRepository;
import ec.uce.propuestas.proyecto.entity.Proyecto;
import ec.uce.propuestas.proyecto.repository.ProyectoRepository;
import ec.uce.propuestas.usuario.audit.EventoLogActividad;
import ec.uce.propuestas.usuario.audit.service.LogActividadService;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Copia/duplica una base de insumos hacia otra base (P-14). Un insumo que el proyecto ya tiene se omite, aunque
 * sea con otro código, y se conserva el suyo. Si el código es de otro insumo, entra con uno derivado (plan 061):
 * dos bases centrales numeran cada una los suyos. «El mismo» es el que lo es para una plantilla: enlazado con el
 * mismo central, con su código o uno derivado, o el único con esa {@link IdentidadInsumo}, en el proyecto y en la base
 * que se copia, salvo que viniera de otro insumo de la misma base central. Cada insumo del proyecto es el mismo que
 * uno solo de la base: omitir otro por él perdería su precio.
 *
 * <p>Plan 07 — el {@code baseId} y el {@code proyectoId} del request son
 * identidades externas UUIDv7. La validación UUIDv7 se aplica en la frontera
 * (v7 obligatorio antes de cualquier acceso al repositorio; no-v7 o mal
 * formado → 400 {@code validacion}). El seam resuelve UUID → BIGINT interno
 * aplicando el scope de owner: una fila ajena o inexistente devuelve 404
 * {@code no-encontrado} (RNF-05) sin filtrar existencia. La fuente CENTRAL
 * permanece legible globalmente, pero su tipo debe ser estrictamente
 * {@code CENTRAL} para evitar que un caller use un {@code baseId} que
 * apunte a una fila ajena de otro tipo.</p>
 */
@ApplicationScoped
public class CopiaBaseService {

    @Inject
    BaseInsumosRepository baseInsumosRepository;

    @Inject
    InsumoRepository insumoRepository;

    @Inject
    BaseInsumosService baseInsumosService;

    @Inject
    ApuRepository apuRepository;

    @Inject
    ProyectoRepository proyectoRepository;

    @Inject
    LogActividadService logActividadService;

    @Inject
    BasesPersonalesService basesPersonalesService;

    /**
     * Copia una base de insumos (CENTRAL, PERSONAL o PROYECTO) hacia la base PROYECTO del
     * proyecto destino del caller. Aplica scope de owner tanto al destino como
     * a la fuente PROYECTO: una fila ajena o de tipo incorrecto devuelve 404
     * (nunca 403 — RNF-05). La fuente CENTRAL es legible globalmente pero debe
     * ser estrictamente CENTRAL y no estar archivada (el seam ya filtra en
     * {@code findCentralActivaByPublicId}).
     *
     * @param req              request con {@code fuenteTipo}, {@code baseId} UUIDv7
     *                         de la fuente, y {@code proyectoId} UUIDv7 del
     *                         destino (el resource lo fija desde el path, ya
     *                         validado como UUIDv7).
     * @param callerUsuarioId  BIGINT interno del caller; se usa para el scope de
     *                         owner en destino y fuente PROYECTO.
     */
    @Transactional
    public CopiaBaseResultadoResponse copiar(CopiarBaseRequest req, Long callerUsuarioId) {
        if (callerUsuarioId == null) {
            throw ProblemaException.noEncontrado("Usuario autenticado no encontrado");
        }
        if (req.proyectoId() == null) {
            throw ProblemaException.validacion("proyectoId requerido");
        }
        if (req.baseId() == null) {
            throw ProblemaException.validacion("baseId requerido");
        }
        if (req.fuenteTipo() == null
                || (!"CENTRAL".equalsIgnoreCase(req.fuenteTipo())
                        && !"PROYECTO".equalsIgnoreCase(req.fuenteTipo())
                        && !"PERSONAL".equalsIgnoreCase(req.fuenteTipo()))) {
            throw ProblemaException.validacion("fuenteTipo debe ser CENTRAL, PERSONAL o PROYECTO");
        }

        // Plan 07 — frontera JSON: ambos ids llegan como UUID; Jackson acepta
        // UUIDv4 bien formado, por lo que validamos v7 antes del lookup. UUID
        // mal formado o no-v7 → 400 validacion (RNF-05).
        UUID destinoProyectoPublicId = UuidV7.parse(req.proyectoId().toString());
        UUID origenPublicId = UuidV7.parse(req.baseId().toString());

        // Destino: scope de owner — un proyecto ajeno devuelve 404 (nunca 403).
        Proyecto destino = proyectoRepository
                .findByPublicIdAndOwnerScope(destinoProyectoPublicId, callerUsuarioId)
                .orElseThrow(() -> ProblemaException.noEncontrado("Proyecto destino no encontrado"));

        BaseInsumos origenBase;
        if ("CENTRAL".equalsIgnoreCase(req.fuenteTipo())) {
            // Fuente CENTRAL — globalmente legible pero debe ser estrictamente CENTRAL.
            // El seam del repositorio ya filtra por tipo y por archivada en findCentralActivaByPublicId.
            origenBase = baseInsumosRepository
                    .findCentralActivaByPublicId(origenPublicId)
                    .orElseThrow(() -> ProblemaException.noEncontrado("Base origen no encontrada"));
        } else if ("PERSONAL".equalsIgnoreCase(req.fuenteTipo())) {
            // Plan 044 — fuente PERSONAL: owner-scoped; ajena o de otro tipo -> 404.
            origenBase = basesPersonalesService
                    .buscarPorPublicId(origenPublicId, callerUsuarioId)
                    .orElseThrow(() -> ProblemaException.noEncontrado("Base origen no encontrada"));
        } else {
            // Fuente PROYECTO — scope de owner: la fila debe pertenecer al caller.
            Proyecto origenProyecto = proyectoRepository
                    .findByPublicIdAndOwnerScope(origenPublicId, callerUsuarioId)
                    .orElseThrow(() -> ProblemaException.noEncontrado("Proyecto origen no encontrado"));
            origenBase = baseInsumosService.obtenerBaseProyecto(origenProyecto.id);
        }
        // Dos copias a la vez elegirían el mismo código derivado.
        apuRepository.lockProyectoCi(destino.id);
        BaseInsumos destinoBase = baseInsumosService.asegurarBaseProyecto(destino.id);
        if (origenBase.id.equals(destinoBase.id)) {
            throw ProblemaException.validacion("No se puede copiar una base sobre sí misma");
        }

        List<Insumo> deLaBase = insumoRepository.listarDeBase(origenBase.id);
        boolean esCentral = origenBase.tipo == TipoBase.CENTRAL;
        Set<Long> vivos = insumoRepository.bloquearCentrales(deLaBase.stream()
                .map(i -> esCentral ? i.id : i.insumoCentralId)
                .filter(Objects::nonNull)
                .toList());
        if (esCentral) {
            // Alguien pudo borrar o archivar la base, o borrar parte de ella, mientras se esperaba.
            if (baseInsumosRepository
                    .findCentralActivaByPublicId(origenPublicId)
                    .isEmpty()) {
                throw ProblemaException.noEncontrado("Base origen no encontrada");
            }
            deLaBase = deLaBase.stream().filter(i -> vivos.contains(i.id)).toList();
        }

        // Solo cuentan los que ya estaban: dos insumos iguales de la misma base entran los dos.
        List<Insumo> deAntes = insumoRepository.listarDeBase(destinoBase.id);
        Map<String, Insumo> porCodigo = deAntes.stream().collect(Collectors.toMap(i -> i.codigo, i -> i));
        Map<IdentidadInsumo, Insumo> unicos = new HashMap<>(IdentidadInsumo.unicos(deAntes));
        // De dos iguales en la base, no se sabe cuál es el del proyecto: omitir uno perdería su precio.
        unicos.keySet().retainAll(IdentidadInsumo.unicos(deLaBase).keySet());
        Map<Long, List<Insumo>> porCentral = deAntes.stream()
                .filter(i -> i.insumoCentralId != null)
                .collect(Collectors.groupingBy(i -> i.insumoCentralId));
        Map<Long, Insumo> centrales = insumoRepository
                .listarPorIds(Stream.concat(porCentral.keySet().stream(), vivos.stream())
                        .collect(Collectors.toSet()))
                .stream()
                .collect(Collectors.toMap(c -> c.id, c -> c));
        // Si su central se acaba de borrar, se copia sin enlace.
        Function<Insumo, Long> centralDe = ins -> {
            Long enlace = esCentral ? ins.id : ins.insumoCentralId;
            return enlace != null && vivos.contains(enlace) ? enlace : null;
        };
        Map<Insumo, Insumo> estaban = yaEstaban(
                deLaBase,
                List.of(
                        (ins, sirve) -> Optional.ofNullable(centralDe.apply(ins))
                                .flatMap(central -> porCentral.getOrDefault(central, List.of()).stream()
                                        .filter(sirve.and(IdentidadInsumo.de(ins)::mismoTipoYUnidad))
                                        .findFirst()),
                        (ins, sirve) -> Optional.ofNullable(porCodigo.get(ins.codigo))
                                .filter(sirve.and(IdentidadInsumo.de(ins)::esDe)),
                        (ins, sirve) -> ResolverInsumoProyectoService.conSuCodigoODerivado(
                                ins,
                                codigo -> Optional.ofNullable(porCodigo.get(codigo)),
                                sirve.and(IdentidadInsumo.de(ins)::esDe)),
                        (ins, sirve) -> Optional.ofNullable(unicos.get(IdentidadInsumo.de(ins)))
                                .filter(sirve)
                                .filter(i -> !IdentidadInsumo.deOtroDeLaMismaBase(
                                        centrales.get(i.insumoCentralId), centrales.get(centralDe.apply(ins))))));
        Set<String> ocupados = new HashSet<>(porCodigo.keySet());

        List<String> omitidos = new ArrayList<>();
        List<OtroCodigo> copiadosConOtroCodigo = new ArrayList<>();
        List<OtroCodigo> omitidosConOtroCodigo = new ArrayList<>();
        for (Insumo ins : deLaBase) {
            Insumo usado = estaban.get(ins);
            boolean estaba = usado != null;
            if (estaba) {
                omitidos.add(ins.codigo);
            } else {
                usado = ResolverInsumoProyectoService.copiaConCodigoLibre(
                        ins, centralDe.apply(ins), ocupados::contains);
                usado.baseId = destinoBase.id;
                insumoRepository.persist(usado);
                ocupados.add(usado.codigo);
            }
            if (!usado.codigo.equals(ins.codigo)) {
                (estaba ? omitidosConOtroCodigo : copiadosConOtroCodigo)
                        .add(new OtroCodigo(ins.codigo, usado.codigo, usado.descripcion));
            }
        }
        int copiados = deLaBase.size() - omitidos.size();
        baseInsumosRepository.flush();
        logActividadService.emitir(
                callerUsuarioId,
                EventoLogActividad.BASE_COPIADA_A_PROYECTO,
                "base_insumos",
                destinoBase.publicId,
                Map.of(
                        "baseOrigenId",
                        origenBase.publicId,
                        "proyectoDestinoId",
                        destino.publicId,
                        "cantidadInsumos",
                        copiados,
                        "cantidadOmitidos",
                        omitidos.size()));
        return new CopiaBaseResultadoResponse(copiados, omitidos, copiadosConOtroCodigo, omitidosConOtroCodigo);
    }

    /**
     * Qué insumo del proyecto es cada uno de la base. Las maneras de reconocerlo van de la más segura a la menos, cada
     * una para toda la base, y ninguna devuelve uno que ya es el de otro.
     *
     * @param maneras buscan el insumo del proyecto, entre los que sirven
     */
    private static Map<Insumo, Insumo> yaEstaban(
            List<Insumo> deLaBase, List<BiFunction<Insumo, Predicate<Insumo>, Optional<Insumo>>> maneras) {
        Map<Insumo, Insumo> estaban = new HashMap<>();
        Set<Insumo> tomados = new HashSet<>();
        for (var manera : maneras) {
            for (Insumo ins : deLaBase) {
                if (estaban.containsKey(ins)) continue;
                manera.apply(ins, i -> !tomados.contains(i)).ifPresent(i -> {
                    estaban.put(ins, i);
                    tomados.add(i);
                });
            }
        }
        return estaban;
    }
}
