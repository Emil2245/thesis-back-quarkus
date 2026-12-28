package ec.uce.propuestas.plantilla.service;

import ec.uce.propuestas.apu.entity.ApuDetalle;
import ec.uce.propuestas.common.ProblemaException;
import ec.uce.propuestas.insumo.entity.Insumo;
import ec.uce.propuestas.insumo.entity.TipoInsumo;
import ec.uce.propuestas.insumo.repository.BaseInsumosRepository;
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
import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Plan 04 (P-26, N04 §B.4) y plan 053 — busca el insumo que nombra una plantilla. Vale solo el mismo insumo
 * ({@link IdentidadInsumo}: tipo, descripción y unidad), en este orden:
 * <ol>
 *   <li>en el proyecto destino, el que se copió del insumo central que nombra la plantilla, aunque el texto del
 *       central se corrigiera después (plan 060);</li>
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
    BaseInsumosRepository baseInsumosRepository;

    @Inject
    ProyectoRepository proyectoRepository;

    /** El insumo PROYECTO a usar, si alguno vale, y la advertencia, si hay algo que avisar. */
    public record Resultado(Optional<Insumo> insumoProyecto, AdvertenciaPlantillaResponse advertencia) {

        static Resultado pendiente(AdvertenciaPlantillaResponse advertencia) {
            return new Resultado(Optional.empty(), advertencia);
        }
    }

    /**
     * Lee de una vez los insumos del proyecto y los de las demás bases que pueden servir para estas
     * referencias. Se llama con el proyecto ya bloqueado.
     */
    @Transactional
    public InsumosDelProyecto leerInsumos(Long proyectoId, Collection<ReferenciaInsumo> referencias) {
        Proyecto proyecto = proyectoRepository
                .findByIdOptional(proyectoId)
                .orElseThrow(() -> ProblemaException.noEncontrado("Proyecto no encontrado"));
        Set<String> raices = referencias.stream()
                .map(ReferenciaInsumo::codigo)
                .filter(c -> c != null && !c.isBlank())
                .map(CodigoDerivado::raiz)
                .collect(Collectors.toSet());
        List<Insumo> propios = insumoRepository.listarDeProyecto(proyectoId);
        List<Insumo> deOtrasBases = insumoRepository.listarPorRaizDeCodigo(raices, proyecto.usuarioId);
        // También los de una base central archivada: el enlace basta para reconocer lo que se copió de ella.
        Set<Long> copiados = propios.stream()
                .map(i -> i.insumoCentralId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Set<Long> basesCentrales = deOtrasBases.isEmpty()
                ? Set.of()
                : baseInsumosRepository.listarCentralesActivas().stream()
                        .map(b -> b.id)
                        .collect(Collectors.toSet());
        return new InsumosDelProyecto(
                proyecto, propios, deOtrasBases, basesCentrales, insumoRepository.listarPorIds(copiados));
    }

    /**
     * Arma un APU con las filas de una plantilla, sin guardar nada. Cada fila lleva su insumo del proyecto o
     * queda pendiente. Si la plantilla no trae herramienta menor en EQUIPO se añade la primera, salvo que diga
     * que el APU original no la tenía (plan 053).
     *
     * @param advertencias recibe las que haya que avisar, una por insumo
     */
    ApuDePlantilla armar(
            String codigo,
            String descripcion,
            String unidad,
            List<? extends FilaDePlantilla> filas,
            boolean sinHerramientaMenor,
            InsumosDelProyecto insumos,
            Set<AdvertenciaPlantillaResponse> advertencias) {
        List<ApuDePlantilla.Fila> armadas = new ArrayList<>();
        Map<SeccionTipo, Integer> usadas = new EnumMap<>(SeccionTipo.class);
        BigDecimal porcentajeHm = null;
        boolean conHm = filas.stream()
                .anyMatch(
                        f -> f.esHerramientaMenor() && SeccionTipo.EQUIPO.name().equals(f.seccionTipo()));
        if (!conHm && !sinHerramientaMenor) {
            armadas.add(herramientaMenor(SeccionTipo.EQUIPO));
            usadas.put(SeccionTipo.EQUIPO, 1);
        }
        for (FilaDePlantilla f : filas) {
            SeccionTipo seccion;
            try {
                seccion = SeccionTipo.valueOf(f.seccionTipo());
            } catch (IllegalArgumentException | NullPointerException e) {
                continue;
            }
            ApuDePlantilla.Fila armada;
            if (f.esHerramientaMenor()) {
                armada = herramientaMenor(seccion);
                porcentajeHm = f.porcentajeHerramientaMenor();
            } else {
                armada = conInsumo(f, seccion, insumos, advertencias);
            }
            armada.detalle().orden = usadas.merge(seccion, 1, Integer::sum).shortValue();
            armadas.add(armada);
        }
        return new ApuDePlantilla(codigo, descripcion, unidad, porcentajeHm, armadas);
    }

    private static ApuDePlantilla.Fila herramientaMenor(SeccionTipo seccion) {
        ApuDetalle d = new ApuDetalle();
        d.esHerramientaMenor = true;
        d.descripcion = "Herramienta Menor";
        d.orden = 1;
        return new ApuDePlantilla.Fila(seccion, d, null);
    }

    private ApuDePlantilla.Fila conInsumo(
            FilaDePlantilla origen,
            SeccionTipo seccion,
            InsumosDelProyecto insumos,
            Set<AdvertenciaPlantillaResponse> advertencias) {
        boolean porHora = seccion == SeccionTipo.EQUIPO || seccion == SeccionTipo.MANO_OBRA;
        ApuDetalle d = new ApuDetalle();
        d.cantidad = origen.cantidad() != null ? origen.cantidad() : BigDecimal.ONE;
        if (porHora) d.rendimiento = origen.rendimiento() != null ? origen.rendimiento() : BigDecimal.ONE;

        ReferenciaInsumo referencia = origen.insumo();
        Resultado resultado = resolver(referencia, seccion, insumos);
        if (resultado.advertencia() != null) advertencias.add(resultado.advertencia());
        Insumo insumo = resultado.insumoProyecto().orElse(null);
        String unidad;
        if (insumo != null) {
            d.descripcion = insumo.descripcion;
            unidad = insumo.unidad;
        } else {
            d.descripcion = Optional.ofNullable(referencia.descripcion())
                    .or(() -> Optional.ofNullable(referencia.codigo()))
                    .orElse("(código ausente)");
            unidad = referencia.unidad() == null ? "u" : referencia.unidad();
            if (porHora) {
                d.tarifaJornal = BigDecimal.ZERO;
            } else {
                d.precioUnitarioTarifa = BigDecimal.ZERO;
            }
        }
        d.unidad = porHora ? "h" : unidad;
        return new ApuDePlantilla.Fila(seccion, d, insumo);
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
                : delProyecto
                        .copiadoDelCentral(codigo, identidad.get())
                        .or(() -> conEseCodigo.filter(identidad.get()::esDe))
                        .or(() -> delProyecto
                                .conMismaRaiz(codigo)
                                .filter(identidad.get()::esDe)
                                .findFirst())
                        .or(() -> delProyecto.unicoDeAntes(identidad.get()));

        boolean estaba = usado.isPresent();
        List<Insumo> enOtrasBases = estaba
                ? List.of()
                : delProyecto
                        .conMismaRaizEnOtrasBases(codigo)
                        .filter(i -> i.codigo.equals(codigo))
                        .toList();
        if (!estaba) {
            usado = enOtrasBases.stream()
                    .filter(i -> identidad.map(buscada -> buscada.esDe(i)).orElse(i.tipo == tipo))
                    .findFirst()
                    .or(() -> identidad.flatMap(buscada -> delProyecto
                            .conMismaRaizEnOtrasBases(codigo)
                            .filter(buscada::esDe)
                            .findFirst()))
                    .map(delProyecto::traer);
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
}
