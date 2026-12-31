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
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Predicate;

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
 *   <li>Si el insumo fuente es de una base CENTRAL archivada, no es visible: {@code 404 no-encontrado}. Las
 *       copias que ya estén en el proyecto siguen valiendo.</li>
 *   <li>Si el insumo fuente es PERSONAL de un dueño distinto al del proyecto,
 *       no es visible: {@code 404 no-encontrado}.</li>
 *   <li>Si el proyecto ya tiene una copia de ese insumo central, se reusa aunque el texto
 *       haya cambiado, salvo que el tipo o la unidad sean otros (plan 060).</li>
 *   <li>Si la base destino ya tiene el mismo insumo con ese {@code codigo}, se reusa
 *       y NO se crea una fila nueva. «El mismo» es mismo tipo, descripción y unidad
 *       ({@link IdentidadInsumo}). Ediciones posteriores del insumo fuente NO se
 *       propagan al destino — la copia es independiente.</li>
 *   <li>Si ese {@code codigo} es de otro insumo, se copia con un código derivado
 *       ({@link CodigoDerivado}): nunca se sustituye uno por otro (plan 053).</li>
 * </ul>
 *
 * <p>Plan 07 — {@link #elegir} recibe el {@code publicId} UUIDv7 del insumo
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

    /** @param precioDeFila precio propio de la fila; {@code null} si usa el del insumo */
    public record Eleccion(Insumo insumo, BigDecimal precioDeFila) {}

    /**
     * El insumo del proyecto que debe usar la fila, sin cambiar el precio en silencio: si el proyecto ya tiene
     * el mismo insumo con otro precio, exige decir cuál usar y, si no, responde 409
     * {@code insumo-precio-distinto} con los dos precios. Si lo que tiene con ese código es otro insumo, no hay
     * nada que elegir: se copia el elegido, con su precio y un código derivado.
     */
    @Transactional
    public Eleccion elegir(UUID insumoPublicId, Long proyectoId, Long callerUsuarioId, UsarPrecio usarPrecio) {
        Insumo origen = buscarVisible(insumoPublicId, callerUsuarioId);
        Insumo usado = materializarOReusar(origen.id, proyectoId);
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
                .or(() -> insumoRepository.findCentralActivoByPublicId(insumoPublicId))
                .orElseThrow(() -> ProblemaException.noEncontrado("Insumo no encontrado"));
    }

    /** El insumo del proyecto que corresponde al elegido: él mismo, el que ya tenía igual o una copia nueva. */
    @Transactional
    Insumo materializarOReusar(Long insumoId, Long proyectoId) {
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
                return copiarOReusar(origen, origen.insumoCentralId, proyectoId);
            }
            case CENTRAL -> {
                return copiarOReusar(origen, origen.id, proyectoId);
            }
            default -> throw ProblemaException.noEncontrado("Insumo no encontrado");
        }
    }

    /**
     * Asegura la base PROYECTO del proyecto y devuelve el mismo insumo si ya está,
     * o crea una copia independiente con los campos snapshot del origen. La fila
     * nunca pisa una existente (D-07).
     */
    private Insumo copiarOReusar(Insumo origen, Long centralId, Long proyectoId) {
        Long base = baseInsumosService.asegurarBaseProyecto(proyectoId).id;
        Insumo usado = mismoOCopia(origen, centralId, base);
        if (usado.id == null) {
            usado.baseId = base;
            // Un administrador pudo borrarlo mientras tanto: la copia entra sin enlace.
            if (centralId != null
                    && insumoRepository.bloquearCentrales(List.of(centralId)).isEmpty()) usado.insumoCentralId = null;
            insumoRepository.persist(usado);
        }
        return usado;
    }

    /** El insumo del proyecto que se reutilizaría al elegir ese insumo central, si ya lo tiene. */
    public Optional<Insumo> yaEnProyecto(Insumo central, Long baseProyectoId) {
        return Optional.of(mismoOCopia(central, central.id, baseProyectoId)).filter(i -> i.id != null);
    }

    private Insumo mismoOCopia(Insumo origen, Long centralId, Long base) {
        return mismoOCopia(
                origen,
                centralId,
                centralId == null ? List.of() : insumoRepository.listarPorCentral(base, centralId),
                codigo -> insumoRepository.findByBaseYcodigo(base, codigo));
    }

    /**
     * El mismo insumo si ya está en el proyecto; si no, una copia sin guardar, con el primer código libre.
     *
     * @param centralId el insumo central que es o del que se copió {@code origen}; puede ser nulo
     * @param enlazados los del proyecto que se copiaron de ese insumo central
     * @param conCodigo el insumo del proyecto que tiene ese código
     */
    public static Insumo mismoOCopia(
            Insumo origen, Long centralId, List<Insumo> enlazados, Function<String, Optional<Insumo>> conCodigo) {
        return elMismo(origen, enlazados, conCodigo)
                .orElseGet(() -> copiaConCodigoLibre(
                        origen, centralId, c -> conCodigo.apply(c).isPresent()));
    }

    /** El que se copió del mismo insumo central o el que tiene ese código, o uno derivado de él, y es el mismo. */
    static Optional<Insumo> elMismo(
            Insumo origen, List<Insumo> enlazados, Function<String, Optional<Insumo>> conCodigo) {
        IdentidadInsumo buscado = IdentidadInsumo.de(origen);
        Optional<Insumo> enlazado =
                enlazados.stream().filter(buscado::mismoTipoYUnidad).findFirst();
        if (enlazado.isPresent()) return enlazado;
        return conSuCodigoODerivado(origen, conCodigo, buscado::esDe);
    }

    /** El primero que sirve de los que tienen su código, o el {@code (2)}, el {@code (3)}… hasta uno libre. */
    static Optional<Insumo> conSuCodigoODerivado(
            Insumo origen, Function<String, Optional<Insumo>> conCodigo, Predicate<Insumo> sirve) {
        Optional<Insumo> ocupante = conCodigo.apply(origen.codigo);
        for (int numero = 2; ocupante.isPresent() && !sirve.test(ocupante.get()); numero++) {
            ocupante = conCodigo.apply(CodigoDerivado.derivar(origen.codigo, numero));
        }
        return ocupante;
    }

    /** Copia sin guardar, con su código o el primero derivado de él que esté libre. */
    static Insumo copiaConCodigoLibre(Insumo origen, Long centralId, Predicate<String> ocupado) {
        String codigo = origen.codigo;
        for (int numero = 2; ocupado.test(codigo); numero++) codigo = CodigoDerivado.derivar(origen.codigo, numero);
        return copia(origen, codigo, centralId);
    }

    /** Copia sin guardar. La fecha es la del precio del original: copiarlo no lo revisa. */
    static Insumo copia(Insumo origen, String codigo, Long centralId) {
        Insumo copia = new Insumo();
        copia.codigo = codigo;
        copia.tipo = origen.tipo;
        copia.descripcion = origen.descripcion;
        copia.unidad = origen.unidad;
        copia.precioUnitario = origen.precioUnitario;
        copia.updatedAt = origen.updatedAt;
        copia.insumoCentralId = centralId;
        return copia;
    }
}
