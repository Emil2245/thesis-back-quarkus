package ec.uce.propuestas.plantilla.service;

import ec.uce.propuestas.apu.entity.ApuDetalle;
import ec.uce.propuestas.insumo.entity.Insumo;
import ec.uce.propuestas.insumo.entity.TipoBase;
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
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/**
 * Plan 04 (P-26, N04 §B.4) y plan 053 — busca el insumo que nombra una plantilla, en este orden:
 * <ol>
 *   <li>la base del proyecto destino, que se reutiliza (D-07);</li>
 *   <li>las bases CENTRAL no archivadas;</li>
 *   <li>las bases PERSONAL no archivadas del dueño del proyecto.</li>
 * </ol>
 * Dentro de cada una gana el insumo más antiguo. Lo que no está en el proyecto se copia con
 * {@link ResolverInsumoProyectoService}.
 *
 * <p><b>Cuándo vale un candidato.</b> Mismo código y misma identidad ({@link IdentidadInsumo}): tipo,
 * descripción y unidad. Si el primero no coincide se sigue con los demás. Una plantilla antigua no trae
 * descripción ni unidad; para ella basta el tipo, como antes.
 *
 * <p><b>Códigos derivados.</b> Si ningún código exacto sirve, se prueban los de la misma raíz
 * ({@link CodigoDerivado}): una plantilla guardada con {@code EQ-0001 (2)} encuentra el {@code EQ-0001}
 * del catálogo, y al revés. La identidad evita confundirlos.
 *
 * <p>Si nada coincide, la fila queda pendiente: sin insumo, con precio 0, y con la descripción y la unidad
 * de la plantilla. La advertencia distingue si el código no existe o si es de otro insumo.
 */
@ApplicationScoped
public class ResolverInsumoPlantillaService {

    private record Candidato(Insumo insumo, TipoBase base) {}

    @Inject
    InsumoRepository insumoRepository;

    @Inject
    ProyectoRepository proyectoRepository;

    @Inject
    ResolverInsumoProyectoService resolverInsumoProyecto;

    /** El insumo PROYECTO a usar o, si no hay ninguno que valga, la advertencia. */
    public record Resultado(Optional<Insumo> insumoProyecto, AdvertenciaPlantillaResponse advertencia) {

        static Resultado encontrado(Insumo insumo) {
            return new Resultado(Optional.of(insumo), null);
        }

        static Resultado pendiente(AdvertenciaPlantillaResponse advertencia) {
            return new Resultado(Optional.empty(), advertencia);
        }
    }

    /**
     * Escribe en la fila el insumo que nombra la plantilla o la deja pendiente.
     *
     * @return la advertencia, si quedó pendiente
     */
    @Transactional
    public Optional<AdvertenciaPlantillaResponse> asignar(
            ApuDetalle fila, ReferenciaInsumo referencia, SeccionTipo seccion, Long proyectoId) {
        Resultado resultado = resolver(referencia, seccion, proyectoId);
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
     * @param referencia insumo que nombra la plantilla; sin código queda pendiente
     * @param seccion    sección destino del APU; fija el tipo de insumo
     * @param proyectoId BIGINT del proyecto dueño del APU destino
     */
    @Transactional
    public Resultado resolver(ReferenciaInsumo referencia, SeccionTipo seccion, Long proyectoId) {
        String codigo = referencia.codigo();
        Proyecto proyecto = proyectoRepository.findById(proyectoId);
        if (codigo == null || codigo.isBlank() || proyecto == null) {
            return Resultado.pendiente(AdvertenciaPlantillaResponse.noExiste(codigo == null ? "" : codigo));
        }
        TipoInsumo tipo = TipoInsumo.valueOf(seccion.name());
        Optional<IdentidadInsumo> identidad = referencia.identidad(tipo);

        List<Candidato> delCodigo = conCodigo(codigo, proyecto);
        Optional<Candidato> elegido = delCodigo.stream()
                .filter(c ->
                        identidad.map(buscada -> buscada.esDe(c.insumo())).orElseGet(() -> c.insumo().tipo == tipo))
                .findFirst();
        if (elegido.isEmpty() && identidad.isPresent()) {
            elegido = conMismaRaiz(codigo, tipo, proyecto).stream()
                    .filter(c -> identidad.get().esDe(c.insumo()))
                    .findFirst();
        }
        if (elegido.isPresent()) {
            Insumo insumo = elegido.get().insumo();
            return Resultado.encontrado(
                    elegido.get().base() == TipoBase.PROYECTO
                            ? insumo
                            : resolverInsumoProyecto.materializarOReusar(insumo.id, proyectoId));
        }
        return Resultado.pendiente(
                identidad.isEmpty() || delCodigo.isEmpty()
                        ? AdvertenciaPlantillaResponse.noExiste(codigo)
                        : AdvertenciaPlantillaResponse.otroInsumo(
                                referencia, delCodigo.getFirst().insumo()));
    }

    private List<Candidato> conCodigo(String codigo, Proyecto proyecto) {
        return buscar("i.codigo = ?1", proyecto, codigo);
    }

    /** Códigos derivados entre sí. Solo se usa cuando el exacto no sirvió. */
    private List<Candidato> conMismaRaiz(String codigo, TipoInsumo tipo, Proyecto proyecto) {
        String raiz = CodigoDerivado.raiz(codigo);
        return buscar("i.tipo = ?4 and (i.codigo = ?1 or locate(?5, i.codigo) = 1)", proyecto, raiz, tipo, raiz + " (")
                .stream()
                .filter(c -> CodigoDerivado.raiz(c.insumo().codigo).equals(raiz))
                .toList();
    }

    /** Insumos visibles para el proyecto que cumplen la condición, en el orden de búsqueda. */
    private List<Candidato> buscar(String condicion, Proyecto proyecto, String codigo, Object... demas) {
        var consulta = insumoRepository
                .getEntityManager()
                .createQuery(
                        "select i, b.tipo from Insumo i, BaseInsumos b where i.baseId = b.id and (" + condicion + ") "
                                + "and ((b.tipo = TipoBase.PROYECTO and b.proyectoId = ?2) "
                                + "or (b.archivada = false and (b.tipo = TipoBase.CENTRAL "
                                + "or (b.tipo = TipoBase.PERSONAL and b.usuarioId = ?3)))) order by i.id",
                        Object[].class)
                .setParameter(1, codigo)
                .setParameter(2, proyecto.id)
                .setParameter(3, proyecto.usuarioId);
        for (int i = 0; i < demas.length; i++) {
            consulta.setParameter(4 + i, demas[i]);
        }
        return consulta.getResultList().stream()
                .map(f -> new Candidato((Insumo) f[0], (TipoBase) f[1]))
                .sorted(Comparator.comparingInt(c -> orden(c.base())))
                .toList();
    }

    private static int orden(TipoBase base) {
        return switch (base) {
            case PROYECTO -> 0;
            case CENTRAL -> 1;
            case PERSONAL -> 2;
        };
    }
}
