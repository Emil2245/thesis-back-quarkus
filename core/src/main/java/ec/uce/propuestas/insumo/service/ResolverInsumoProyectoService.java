package ec.uce.propuestas.insumo.service;

import ec.uce.propuestas.common.ProblemaException;
import ec.uce.propuestas.insumo.dto.UsarPrecio;
import ec.uce.propuestas.insumo.entity.BaseInsumos;
import ec.uce.propuestas.insumo.entity.Insumo;
import ec.uce.propuestas.insumo.repository.BaseInsumosRepository;
import ec.uce.propuestas.insumo.repository.InsumoRepository;
import ec.uce.propuestas.proyecto.entity.Proyecto;
import ec.uce.propuestas.proyecto.repository.ProyectoRepository;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import java.math.BigDecimal;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;

/**
 * Resolver de "copia al usar" (N04 §A9, plan 02 §2): garantiza que toda fila de
 * {@code apu_detalle.insumo_id} apunte a un insumo de la base PROYECTO del APU.
 *
 * <p>Reglas:
 * <ul>
 *   <li>Si el insumo fuente ya es PROYECTO y pertenece al mismo proyecto, se reusa
 *       tal cual — no se duplica.</li>
 *   <li>Si el insumo fuente es PROYECTO pero de OTRO proyecto, no es visible:
 *       {@code 404 no-encontrado} (sin filtrar existencia ajena, RNF-05).</li>
 *   <li>Si el insumo fuente es CENTRAL o PERSONAL (del dueño del proyecto), se
 *       materializa una copia independiente en la base PROYECTO del proyecto.
 *       El {@code publicId} lo genera la BD (UUIDv7) — N04 §A9 garantiza
 *       identidad externa fresca por copia.</li>
 *   <li>Si el insumo fuente es PERSONAL de un dueño distinto al del proyecto,
 *       no es visible: {@code 404 no-encontrado}.</li>
 *   <li>Si la base destino ya tiene el mismo insumo con ese {@code codigo}, se reusa
 *       y NO se crea una fila nueva. «El mismo» es mismo tipo, descripción y unidad
 *       ({@link IdentidadInsumo}). Ediciones posteriores del insumo fuente NO se
 *       propagan al destino — la copia es independiente.</li>
 *   <li>Si ese {@code codigo} es de otro insumo, se copia con un código derivado
 *       ({@link CodigoDerivado}): nunca se sustituye uno por otro (plan 053).</li>
 * </ul>
 *
 * <p>Plan 07 — el método público recibe el {@code publicId} UUIDv7 del insumo
 * fuente (ya validado por owner en la capa de resource). El seam resuelve
 * UUID → BIGINT interno vía {@code InsumoRepository.findByPublicIdAndOwnerScope};
 * una entrada ajena o inexistente devuelve 404 (RNF-05). El resto del método
 * opera con BIGINTs internos.</p>
 */
@ApplicationScoped
public class ResolverInsumoProyectoService {

    @Inject
    BaseInsumosRepository baseInsumosRepository;

    @Inject
    InsumoRepository insumoRepository;

    @Inject
    ProyectoRepository proyectoRepository;

    @Inject
    BaseInsumosService baseInsumosService;

    /**
     * Variante principal — el caller llega con el {@code publicId} UUIDv7 del
     * insumo fuente y el {@code proyectoId} BIGINT interno (ya resuelto en la
     * capa de resource al validar owner del APU). Devuelve el insumo PROYECTO
     * que el APU debe referenciar. Materializa una copia si el origen es
     * CENTRAL o PERSONAL (del dueño del proyecto); reusa el existente si el
     * origen ya es PROYECTO del mismo proyecto o si la base destino ya tiene el
     * mismo insumo.
     *
     * @param insumoPublicId identidad externa UUIDv7 del insumo fuente (ya validada por owner)
     * @param proyectoId     BIGINT interno del proyecto dueño del APU
     * @param callerUsuarioId BIGINT interno del caller — usado para validar owner del insumo
     * @return insumo PROYECTO usable para {@code apu_detalle.insumo_id}
     */
    @Transactional
    public Insumo materializarOReusar(UUID insumoPublicId, Long proyectoId, Long callerUsuarioId) {
        return materializarOReusarDesdeInterno(buscarVisible(insumoPublicId, callerUsuarioId).id, proyectoId);
    }

    /** @param precioDeFila precio propio de la fila; {@code null} si usa el del insumo */
    public record Eleccion(Insumo insumo, BigDecimal precioDeFila) {}

    /**
     * Como {@link #materializarOReusar(UUID, Long, Long)}, pero no cambia el precio en silencio:
     * si el proyecto ya tiene el mismo insumo con otro precio, exige decir cuál usar y, si no,
     * responde 409 {@code insumo-precio-distinto} con los dos precios. Si lo que tiene con ese código
     * es otro insumo, no hay nada que elegir: se copia el elegido, con su precio y un código derivado.
     */
    @Transactional
    public Eleccion elegir(UUID insumoPublicId, Long proyectoId, Long callerUsuarioId, UsarPrecio usarPrecio) {
        Insumo origen = buscarVisible(insumoPublicId, callerUsuarioId);
        Insumo usado = materializarOReusarDesdeInterno(origen.id, proyectoId);
        if (origen.precioUnitario.compareTo(usado.precioUnitario) == 0 || usarPrecio == UsarPrecio.PROYECTO) {
            return new Eleccion(usado, null);
        }
        if (usarPrecio == UsarPrecio.ELEGIDO) {
            return new Eleccion(usado, origen.precioUnitario);
        }
        throw ProblemaException.conDetalles(
                409,
                "insumo-precio-distinto",
                "El proyecto ya tiene el insumo %s con otro precio: elija cuál usar".formatted(usado.codigo),
                Map.of(
                        "codigo", usado.codigo,
                        "precioProyecto", usado.precioUnitario,
                        "unidadProyecto", usado.unidad,
                        "precioElegido", origen.precioUnitario,
                        "unidadElegida", origen.unidad));
    }

    private Insumo buscarVisible(UUID insumoPublicId, Long callerUsuarioId) {
        return insumoRepository
                .findByPublicIdAndOwnerScope(insumoPublicId, callerUsuarioId)
                .or(() -> insumoRepository.findCentralByPublicId(insumoPublicId))
                .orElseThrow(() -> ProblemaException.noEncontrado("Insumo no encontrado"));
    }

    /**
     * Variante interna — recibe el BIGINT del insumo fuente (usado por paths
     * legacy y por los seeds de los recursos que ya validaron owner en la
     * capa superior).
     */
    @Transactional
    public Insumo materializarOReusar(Long insumoId, Long proyectoId) {
        return materializarOReusarDesdeInterno(insumoId, proyectoId);
    }

    private Insumo materializarOReusarDesdeInterno(Long insumoId, Long proyectoId) {
        Insumo origen = insumoRepository.findById(insumoId);
        if (origen == null) {
            throw ProblemaException.noEncontrado("Insumo no encontrado");
        }
        BaseInsumos baseOrigen = baseInsumosRepository.findById(origen.baseId);
        if (baseOrigen == null) {
            throw ProblemaException.noEncontrado("Base de insumo no encontrada");
        }

        switch (baseOrigen.tipo) {
            case PROYECTO -> {
                if (proyectoId.equals(baseOrigen.proyectoId)) {
                    return origen;
                }
                throw ProblemaException.noEncontrado("Insumo no encontrado");
            }
            case PERSONAL -> {
                Proyecto proyecto = proyectoRepository.findById(proyectoId);
                if (proyecto == null) {
                    throw ProblemaException.noEncontrado("Proyecto no encontrado");
                }
                if (!proyecto.usuarioId.equals(baseOrigen.usuarioId)) {
                    throw ProblemaException.noEncontrado("Insumo no encontrado");
                }
                return copiarOReusar(origen, proyectoId);
            }
            case CENTRAL -> {
                return copiarOReusar(origen, proyectoId);
            }
            default -> throw ProblemaException.noEncontrado("Insumo no encontrado");
        }
    }

    /**
     * Asegura la base PROYECTO del proyecto y devuelve el mismo insumo si ya está,
     * o crea una copia independiente con los campos snapshot del origen. La fila
     * nunca pisa una existente (D-07).
     */
    private Insumo copiarOReusar(Insumo origen, Long proyectoId) {
        Long base = baseInsumosService.asegurarBaseProyecto(proyectoId).id;
        Insumo usado = mismoOCopia(origen, codigo -> insumoRepository.findByBaseYcodigo(base, codigo));
        if (usado.id == null) {
            usado.baseId = base;
            insumoRepository.persist(usado);
        }
        return usado;
    }

    /** El insumo del proyecto que se reutilizaría al elegir {@code origen}, si ya lo tiene. */
    public Optional<Insumo> yaEnProyecto(Insumo origen, Long baseProyectoId) {
        return Optional.of(mismoOCopia(origen, codigo -> insumoRepository.findByBaseYcodigo(baseProyectoId, codigo)))
                .filter(i -> i.id != null);
    }

    /**
     * El mismo insumo si ya está en el proyecto; si no, una copia sin guardar, con el primer código libre.
     *
     * @param conCodigo el insumo del proyecto que tiene ese código
     */
    public static Insumo mismoOCopia(Insumo origen, Function<String, Optional<Insumo>> conCodigo) {
        IdentidadInsumo buscado = IdentidadInsumo.de(origen);
        String codigo = origen.codigo;
        for (int numero = 2; ; numero++) {
            Optional<Insumo> ocupante = conCodigo.apply(codigo);
            if (ocupante.isPresent() && buscado.esDe(ocupante.get())) return ocupante.get();
            if (ocupante.isEmpty()) {
                Insumo copia = new Insumo();
                copia.codigo = codigo;
                copia.tipo = origen.tipo;
                copia.descripcion = origen.descripcion;
                copia.unidad = origen.unidad;
                copia.precioUnitario = origen.precioUnitario;
                return copia;
            }
            codigo = CodigoDerivado.derivar(origen.codigo, numero);
        }
    }
}
