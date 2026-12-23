package ec.uce.propuestas.plantilla.service;

import ec.uce.propuestas.apu.entity.ApuDetalle;
import ec.uce.propuestas.common.ProblemaException;
import ec.uce.propuestas.insumo.entity.Insumo;
import ec.uce.propuestas.insumo.entity.TipoInsumo;
import ec.uce.propuestas.insumo.repository.InsumoRepository;
import ec.uce.propuestas.insumo.service.CodigoDerivado;
import ec.uce.propuestas.insumo.service.IdentidadInsumo;
import ec.uce.propuestas.insumo.service.ResolverInsumoProyectoService;
import ec.uce.propuestas.motor.SeccionTipo;
import ec.uce.propuestas.plantilla.dto.AdvertenciaPlantillaResponse;
import ec.uce.propuestas.proyecto.entity.Proyecto;
import ec.uce.propuestas.proyecto.repository.ProyectoRepository;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

/**
 * Plan 04 (P-26, N04 §B.4) y plan 053 — busca el insumo que nombra una plantilla. Vale solo el mismo insumo
 * ({@link IdentidadInsumo}: tipo, descripción y unidad), en este orden:
 * <ol>
 *   <li>en el proyecto destino (D-07): por código, por un código derivado de la misma raíz
 *       ({@link CodigoDerivado}) y, si hay exactamente uno, con cualquier código;</li>
 *   <li>en las bases CENTRAL no archivadas y después en las PERSONAL del dueño: por código y, si ninguno
 *       vale, por un código derivado. Gana el insumo más antiguo, que se copia al proyecto con
 *       {@link ResolverInsumoProyectoService}.</li>
 * </ol>
 *
 * <p>Una plantilla antigua no trae descripción ni unidad; para ella basta el código y el tipo, como antes.
 *
 * <p>Si nada coincide, la fila queda pendiente: sin insumo, con precio 0, y con la descripción y la unidad
 * de la plantilla. Se advierte de cada fila pendiente y también de la que usa un código derivado porque el
 * suyo es de otro insumo del proyecto.
 */
@ApplicationScoped
public class ResolverInsumoPlantillaService {

    @Inject
    InsumoRepository insumoRepository;

    @Inject
    ProyectoRepository proyectoRepository;

    @Inject
    ResolverInsumoProyectoService resolverInsumoProyecto;

    /** El insumo PROYECTO a usar, si alguno vale, y la advertencia, si hay algo que avisar. */
    public record Resultado(Optional<Insumo> insumoProyecto, AdvertenciaPlantillaResponse advertencia) {

        static Resultado pendiente(AdvertenciaPlantillaResponse advertencia) {
            return new Resultado(Optional.empty(), advertencia);
        }
    }

    /** Lee los insumos del proyecto; se llama una vez por plantilla aplicada, con el proyecto ya bloqueado. */
    @Transactional
    public InsumosDelProyecto leerInsumos(Long proyectoId) {
        Proyecto proyecto = proyectoRepository
                .findByIdOptional(proyectoId)
                .orElseThrow(() -> ProblemaException.noEncontrado("Proyecto no encontrado"));
        return new InsumosDelProyecto(proyecto, insumoRepository.listarDeProyecto(proyectoId));
    }

    /**
     * Escribe en la fila el insumo que nombra la plantilla o la deja pendiente.
     *
     * @return la advertencia, si hay algo que avisar
     */
    @Transactional
    public Optional<AdvertenciaPlantillaResponse> asignar(
            ApuDetalle fila, ReferenciaInsumo referencia, SeccionTipo seccion, InsumosDelProyecto delProyecto) {
        Resultado resultado = resolver(referencia, seccion, delProyecto);
        String unidad;
        if (resultado.insumoProyecto().isPresent()) {
            Insumo insumo = resultado.insumoProyecto().get();
            fila.insumoId = insumo.id;
            fila.descripcion = insumo.descripcion;
            unidad = insumo.unidad;
        } else {
            fila.insumoId = null;
            fila.descripcion = Optional.ofNullable(referencia.descripcion())
                    .or(() -> Optional.ofNullable(referencia.codigo()))
                    .orElse("(código ausente)");
            unidad = referencia.unidad() == null ? "u" : referencia.unidad();
            switch (seccion) {
                case EQUIPO, MANO_OBRA -> fila.tarifaJornal = BigDecimal.ZERO;
                case MATERIAL, TRANSPORTE -> fila.precioUnitarioTarifa = BigDecimal.ZERO;
            }
        }
        fila.unidad = switch (seccion) {
            case EQUIPO, MANO_OBRA -> "h";
            case MATERIAL, TRANSPORTE -> unidad;
        };
        return Optional.ofNullable(resultado.advertencia());
    }

    /**
     * @param referencia  insumo que nombra la plantilla; sin código queda pendiente
     * @param seccion     sección destino del APU; fija el tipo de insumo
     * @param delProyecto los insumos del proyecto dueño del APU destino
     */
    @Transactional
    public Resultado resolver(ReferenciaInsumo referencia, SeccionTipo seccion, InsumosDelProyecto delProyecto) {
        String codigo = referencia.codigo();
        if (codigo == null || codigo.isBlank()) {
            return Resultado.pendiente(AdvertenciaPlantillaResponse.noExiste(codigo == null ? "" : codigo));
        }
        TipoInsumo tipo = TipoInsumo.valueOf(seccion.name());
        Optional<IdentidadInsumo> identidad = referencia.identidad(tipo);
        Optional<Insumo> conEseCodigo = delProyecto.conCodigo(codigo);

        Optional<Insumo> usado = identidad.isEmpty()
                ? conEseCodigo.filter(i -> i.tipo == tipo)
                : conEseCodigo
                        .filter(identidad.get()::esDe)
                        .or(() -> delProyecto
                                .conMismaRaiz(codigo)
                                .filter(identidad.get()::esDe)
                                .findFirst())
                        .or(() -> delProyecto.unicoDeAntes(identidad.get()));

        boolean estaba = usado.isPresent();
        List<Insumo> enOtrasBases = estaba ? List.of() : conCodigo(codigo, delProyecto.proyecto());
        if (!estaba) {
            usado = enOtrasBases.stream()
                    .filter(i -> identidad.map(buscada -> buscada.esDe(i)).orElse(i.tipo == tipo))
                    .findFirst()
                    .or(() -> identidad.flatMap(buscada -> conMismaRaiz(codigo, tipo, delProyecto.proyecto()).stream()
                            .filter(buscada::esDe)
                            .findFirst()))
                    .map(i -> resolverInsumoProyecto.materializarOReusar(i.id, delProyecto.proyecto().id));
            usado.ifPresent(delProyecto::agregar);
        }

        if (usado.isPresent()) {
            boolean derivado = !usado.get().codigo.equals(codigo)
                    && (!estaba || CodigoDerivado.raiz(usado.get().codigo).equals(CodigoDerivado.raiz(codigo)));
            return new Resultado(usado, derivado ? avisoDeCodigoDerivado(codigo, usado.get(), conEseCodigo) : null);
        }
        Optional<Insumo> otro = conEseCodigo.or(() -> enOtrasBases.stream().findFirst());
        return Resultado.pendiente(
                identidad.isEmpty() || otro.isEmpty()
                        ? AdvertenciaPlantillaResponse.noExiste(codigo)
                        : AdvertenciaPlantillaResponse.otroInsumo(referencia, otro.get()));
    }

    /**
     * El proyecto tiene ese código en otro insumo del mismo tipo, quizá el mismo renombrado: el usuario debe
     * saber que no se usó el suyo. {@code null} si no es el caso.
     */
    private static AdvertenciaPlantillaResponse avisoDeCodigoDerivado(
            String codigo, Insumo usado, Optional<Insumo> conEseCodigo) {
        return conEseCodigo
                .filter(i -> i.tipo == usado.tipo)
                .map(i -> AdvertenciaPlantillaResponse.codigoDerivado(codigo, i, usado))
                .orElse(null);
    }

    private List<Insumo> conCodigo(String codigo, Proyecto proyecto) {
        return buscar("i.codigo = ?1", proyecto, codigo);
    }

    /** Códigos derivados entre sí. Solo se usa cuando el exacto no sirvió. */
    private List<Insumo> conMismaRaiz(String codigo, TipoInsumo tipo, Proyecto proyecto) {
        String raiz = CodigoDerivado.raiz(codigo);
        return buscar("i.tipo = ?3 and (i.codigo = ?1 or locate(?4, i.codigo) = 1)", proyecto, raiz, tipo, raiz + " (")
                .stream()
                .filter(i -> CodigoDerivado.raiz(i.codigo).equals(raiz))
                .toList();
    }

    /** Insumos de las bases CENTRAL y PERSONAL visibles que cumplen la condición, en el orden de búsqueda. */
    private List<Insumo> buscar(String condicion, Proyecto proyecto, String codigo, Object... demas) {
        var consulta = insumoRepository
                .getEntityManager()
                .createQuery(
                        "select i from Insumo i, BaseInsumos b where i.baseId = b.id and (" + condicion + ") "
                                + "and b.archivada = false and (b.tipo = TipoBase.CENTRAL "
                                + "or (b.tipo = TipoBase.PERSONAL and b.usuarioId = ?2)) "
                                + "order by case when b.tipo = TipoBase.CENTRAL then 0 else 1 end, i.id",
                        Insumo.class)
                .setParameter(1, codigo)
                .setParameter(2, proyecto.usuarioId);
        for (int i = 0; i < demas.length; i++) {
            consulta.setParameter(3 + i, demas[i]);
        }
        return consulta.getResultList();
    }
}
