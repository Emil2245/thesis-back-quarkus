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
import java.util.UUID;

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
 *   <li>La deduplicación es estricta por {@code (base_id, codigo)}: si ya existe
 *       una fila con el mismo {@code codigo} en la base destino, se reusa y NO
 *       se crea una nueva. Ediciones posteriores del insumo fuente NO se
 *       propagan al destino — la copia es independiente.</li>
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
     * origen ya es PROYECTO del mismo proyecto o si ya hay una fila con el
     * mismo {@code codigo} en la base destino.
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
     * si el proyecto ya tiene el código con otro precio o unidad, exige decir cuál usar y, si no,
     * responde 409 {@code insumo-precio-distinto} con los dos precios.
     */
    @Transactional
    public Eleccion elegir(UUID insumoPublicId, Long proyectoId, Long callerUsuarioId, UsarPrecio usarPrecio) {
        Insumo origen = buscarVisible(insumoPublicId, callerUsuarioId);
        Insumo usado = materializarOReusarDesdeInterno(origen.id, proyectoId);
        boolean mismaUnidad = origen.unidad.strip().equalsIgnoreCase(usado.unidad.strip());
        boolean mismoPrecio = origen.precioUnitario.compareTo(usado.precioUnitario) == 0;
        // Con otro tipo la fila no es válida: lo rechaza quien la agrega.
        if (usado.tipo != origen.tipo || (mismaUnidad && mismoPrecio) || usarPrecio == UsarPrecio.PROYECTO) {
            return new Eleccion(usado, null);
        }
        if (usarPrecio == UsarPrecio.ELEGIDO && mismaUnidad) {
            return new Eleccion(usado, origen.precioUnitario);
        }
        String mensaje = mismaUnidad
                ? "El proyecto ya tiene el insumo %s con otro precio: elija cuál usar"
                : "El proyecto ya tiene el insumo %s con otra unidad: solo puede usarse el del proyecto";
        throw ProblemaException.conDetalles(
                409,
                "insumo-precio-distinto",
                mensaje.formatted(usado.codigo),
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
     * Asegura la base PROYECTO del proyecto y devuelve la fila {@code (base_id,
     * codigo)} existente, o crea una copia independiente con los campos
     * snapshot del origen. La fila nunca pisa una existente (D-07).
     */
    private Insumo copiarOReusar(Insumo origen, Long proyectoId) {
        BaseInsumos baseDestino = baseInsumosService.asegurarBaseProyecto(proyectoId);
        return insumoRepository.findByBaseYcodigo(baseDestino.id, origen.codigo).orElseGet(() -> {
            Insumo nuevo = new Insumo();
            nuevo.baseId = baseDestino.id;
            nuevo.codigo = origen.codigo;
            nuevo.tipo = origen.tipo;
            nuevo.descripcion = origen.descripcion;
            nuevo.unidad = origen.unidad;
            nuevo.precioUnitario = origen.precioUnitario;
            insumoRepository.persist(nuevo);
            return nuevo;
        });
    }
}
