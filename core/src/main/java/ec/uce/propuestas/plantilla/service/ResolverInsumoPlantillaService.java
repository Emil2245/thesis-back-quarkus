package ec.uce.propuestas.plantilla.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import ec.uce.propuestas.apu.entity.ApuDetalle;
import ec.uce.propuestas.common.ProblemaException;
import ec.uce.propuestas.insumo.entity.BaseInsumos;
import ec.uce.propuestas.insumo.entity.Insumo;
import ec.uce.propuestas.insumo.entity.TipoBase;
import ec.uce.propuestas.insumo.entity.TipoInsumo;
import ec.uce.propuestas.insumo.repository.BaseInsumosRepository;
import ec.uce.propuestas.insumo.repository.InsumoRepository;
import ec.uce.propuestas.insumo.service.CodigoDerivado;
import ec.uce.propuestas.insumo.service.IdentidadInsumo;
import ec.uce.propuestas.insumo.service.ResolverInsumoProyectoService;
import ec.uce.propuestas.motor.SeccionTipo;
import ec.uce.propuestas.plantilla.dto.AdvertenciaPlantillaResponse;
import ec.uce.propuestas.plantilla.repository.PlantillaApuRepository;
import ec.uce.propuestas.plantilla.service.SnapshotApuMapper.SnapshotFila;
import ec.uce.propuestas.proyecto.entity.Proyecto;
import ec.uce.propuestas.proyecto.repository.ProyectoRepository;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Plan 04 (P-26, N04 §B.4) y plan 053 — busca el insumo que nombra una plantilla. Vale solo el mismo insumo
 * ({@link IdentidadInsumo}: tipo, descripción y unidad), en este orden:
 * <ol>
 *   <li>en el proyecto destino, el que se copió del insumo central que nombra la plantilla, por su identificador
 *       (plan 062) o por su texto, aunque el del central se corrigiera después (plan 060);</li>
 *   <li>en el proyecto destino (D-07): por código, por un código derivado de la misma raíz
 *       ({@link CodigoDerivado}) y, si hay exactamente uno, con cualquier código;</li>
 *   <li>ese insumo central, si su base no está archivada;</li>
 *   <li>en las bases CENTRAL no archivadas y después en las PERSONAL del dueño: por código y, si ninguno
 *       vale, por un código derivado. Gana el insumo más antiguo, que se copia al proyecto con
 *       {@link ResolverInsumoProyectoService}.</li>
 * </ol>
 *
 * <p>Un documento puede traer dos insumos con el mismo texto y distinto precio: uno del proyecto que se copió del
 * otro no vale por su texto (plan 062).
 *
 * <p>Una plantilla antigua no trae descripción ni unidad; para ella basta el código y el tipo, como antes.
 *
 * <p>Si nada coincide, la fila queda pendiente: sin insumo, con precio 0, y con la descripción y la unidad
 * de la plantilla. Se advierte de cada fila pendiente, de la que usa un código derivado porque el suyo es de
 * otro insumo del proyecto y de la que usa un insumo que el proyecto ya tenía a otro precio (plan 062).
 */
@ApplicationScoped
public class ResolverInsumoPlantillaService {

    @Inject
    InsumoRepository insumoRepository;

    @Inject
    BaseInsumosRepository baseInsumosRepository;

    @Inject
    ProyectoRepository proyectoRepository;

    @Inject
    PlantillaApuRepository plantillaApuRepository;

    @Inject
    ObjectMapper objectMapper;

    /** El insumo PROYECTO a usar, si alguno vale, y lo que haya que avisar. */
    public record Resultado(Optional<Insumo> insumoProyecto, List<AdvertenciaPlantillaResponse> advertencias) {

        static Resultado pendiente(AdvertenciaPlantillaResponse advertencia) {
            return new Resultado(Optional.empty(), List.of(advertencia));
        }
    }

    /**
     * Cómo nombrar en una plantilla el insumo de cada una de estas filas. Lee de una vez los insumos y sus
     * centrales.
     */
    @Transactional
    public Function<ApuDetalle, ReferenciaInsumo> referencias(Collection<ApuDetalle> filas) {
        Map<Long, Insumo> insumos = porId(filas.stream().map(d -> d.insumoId));
        Map<Long, Insumo> centrales = porId(insumos.values().stream().map(i -> i.insumoCentralId));
        return fila -> {
            Insumo insumo = insumos.get(fila.insumoId);
            return ReferenciaInsumo.de(fila, insumo, insumo == null ? null : centrales.get(insumo.insumoCentralId));
        };
    }

    private Map<Long, Insumo> porId(Stream<Long> ids) {
        return insumoRepository.listarPorIds(ids.filter(Objects::nonNull).collect(Collectors.toSet())).stream()
                .collect(Collectors.toMap(i -> i.id, i -> i));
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
        Set<UUID> nombrados = referencias.stream()
                .map(ReferenciaInsumo::centralId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        List<Insumo> centrales = copiados.isEmpty() && nombrados.isEmpty()
                ? List.of()
                : insumoRepository.list("id in ?1 or publicId in ?2", copiados, nombrados);
        Set<Long> basesCentrales = deOtrasBases.isEmpty() && nombrados.isEmpty() ? Set.of() : centralesActivas();
        return new InsumosDelProyecto(proyecto, propios, deOtrasBases, basesCentrales, centrales);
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
            List<SnapshotFila> filas,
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
        for (SnapshotFila f : filas) {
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
            SnapshotFila origen,
            SeccionTipo seccion,
            InsumosDelProyecto insumos,
            Set<AdvertenciaPlantillaResponse> advertencias) {
        boolean porHora = seccion == SeccionTipo.EQUIPO || seccion == SeccionTipo.MANO_OBRA;
        ApuDetalle d = new ApuDetalle();
        d.cantidad = origen.cantidad() != null ? origen.cantidad() : BigDecimal.ONE;
        if (porHora) d.rendimiento = origen.rendimiento() != null ? origen.rendimiento() : BigDecimal.ONE;

        ReferenciaInsumo referencia = origen.insumo();
        Resultado resultado = resolver(referencia, seccion, insumos);
        advertencias.addAll(resultado.advertencias());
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
        Busqueda buscado = Busqueda.de(referencia, TipoInsumo.valueOf(seccion.name()), delProyecto);
        Optional<IdentidadInsumo> identidad = buscado.identidad();
        Predicate<Insumo> esElMismo = buscado.esElMismo();
        Optional<Insumo> conEseCodigo = delProyecto.conCodigo(codigo);

        Optional<Insumo> usado = identidad.isEmpty()
                ? conEseCodigo.filter(esElMismo)
                : buscado.central()
                        .flatMap(c -> delProyecto.copiadoDe(c, codigo))
                        .or(() -> delProyecto.copiadoDelCentral(codigo, identidad.get()))
                        .or(() -> conEseCodigo.filter(esElMismo))
                        .or(() -> delProyecto
                                .conMismaRaiz(codigo)
                                .filter(esElMismo)
                                .findFirst())
                        .or(() -> buscado.textos().stream()
                                .flatMap(t -> delProyecto.unicoDeAntes(t).stream())
                                .filter(esElMismo)
                                .findFirst());

        // El que se copia si el proyecto no lo tiene; si lo tiene, dice si está a otro precio.
        Optional<Insumo> deFuera = buscado.deFuera(delProyecto);
        boolean estaba = usado.isPresent();
        if (!estaba) usado = deFuera.map(delProyecto::traer);

        if (usado.isPresent()) {
            Insumo elegido = usado.get();
            List<AdvertenciaPlantillaResponse> avisos = new ArrayList<>();
            boolean derivado = !elegido.codigo.equals(codigo)
                    && (!estaba || CodigoDerivado.raiz(elegido.codigo).equals(CodigoDerivado.raiz(codigo)));
            if (derivado) avisoDeCodigoDerivado(codigo, elegido, conEseCodigo).ifPresent(avisos::add);
            // Sin descripción no se sabe si el de fuera es el mismo insumo.
            deFuera.filter(i -> identidad.isPresent() && i.precioUnitario.compareTo(elegido.precioUnitario) != 0)
                    .ifPresent(i -> avisos.add(AdvertenciaPlantillaResponse.otroPrecio(codigo, elegido, i)));
            return new Resultado(usado, avisos);
        }
        if (identidad.isEmpty()) return Resultado.pendiente(AdvertenciaPlantillaResponse.noExiste(codigo));
        return Resultado.pendiente(conEseCodigo
                .map(otro -> AdvertenciaPlantillaResponse.otroInsumo(referencia, otro))
                .orElseGet(() -> AdvertenciaPlantillaResponse.noDisponible(referencia)));
    }

    /**
     * Lo que se busca para una referencia.
     *
     * @param central   el insumo central que nombra, si existe y conserva su tipo y su unidad
     * @param textos    el de la plantilla y el que tiene ahora su central, que pudo corregirse después
     * @param esElMismo si un insumo vale como el que se busca
     */
    private record Busqueda(
            String codigo,
            Optional<IdentidadInsumo> identidad,
            Optional<Insumo> central,
            List<IdentidadInsumo> textos,
            Predicate<Insumo> esElMismo) {

        static Busqueda de(ReferenciaInsumo referencia, TipoInsumo tipo, InsumosDelProyecto insumos) {
            Optional<IdentidadInsumo> identidad = referencia.identidad(tipo);
            Optional<Insumo> central = insumos.central(referencia.centralId())
                    .filter(c -> identidad
                            .filter(buscada -> buscada.mismoTipoYUnidad(c))
                            .isPresent());
            List<IdentidadInsumo> textos = Stream.concat(identidad.stream(), central.map(IdentidadInsumo::de).stream())
                    .distinct()
                    .toList();
            Predicate<Insumo> esElMismo = i -> identidad.isEmpty()
                    ? i.tipo == tipo
                    : textos.contains(IdentidadInsumo.de(i))
                            && central.filter(c -> insumos.vieneDeOtroDeSuBase(i, c))
                                    .isEmpty();
            return new Busqueda(referencia.codigo(), identidad, central, textos, esElMismo);
        }

        /** El que se tomaría de las demás bases. */
        Optional<Insumo> deFuera(InsumosDelProyecto insumos) {
            return central.filter(insumos::disponible)
                    .or(() -> insumos.conMismaRaizEnOtrasBases(codigo)
                            .filter(i -> i.codigo.equals(codigo))
                            .filter(esElMismo)
                            .findFirst())
                    .or(() -> identidad.isEmpty()
                            ? Optional.empty()
                            : insumos.conMismaRaizEnOtrasBases(codigo)
                                    .filter(esElMismo)
                                    .findFirst());
        }
    }

    /**
     * Cuántas plantillas dejarían de reconocer este insumo si cambiara de tipo (plan 066): las que lo nombran por su
     * identificador y las que hoy lo tomarían para un proyecto que aún no lo tiene. Uno igual en otra base no cuenta
     * mientras la plantilla pueda usar el que nombra. El de un proyecto nunca cuenta: la plantilla no lo nombra a él,
     * sino al central del que vino o su texto.
     */
    @Transactional
    public long contarPlantillasQueToman(Insumo insumo) {
        BaseInsumos base = baseInsumosRepository.findById(insumo.baseId);
        if (base == null || base.tipo == TipoBase.PROYECTO) return 0;
        String raiz = CodigoDerivado.raiz(insumo.codigo);
        List<PlantillaApuRepository.Linea> lineas =
                plantillaApuRepository.lineasQueNombran(insumo.publicId, insumo.tipo.name(), raiz, base.usuarioId);
        if (lineas.isEmpty()) return 0;
        Map<PlantillaApuRepository.Linea, ReferenciaInsumo> referencias =
                lineas.stream().distinct().collect(Collectors.toMap(l -> l, this::referencia));
        List<Insumo> nombrados = insumoRepository.list(
                "publicId in ?1",
                referencias.values().stream()
                        .map(ReferenciaInsumo::centralId)
                        .filter(Objects::nonNull)
                        .collect(Collectors.toSet()));
        Set<Long> activas = centralesActivas();
        // Cada dueño ve sus bases personales. Una de SISTEMA la aplica cualquiera: solo cuentan las centrales y, si se
        // edita un insumo personal, las de su dueño.
        Map<Optional<Long>, InsumosDelProyecto> visibles = new HashMap<>();
        return lineas.stream()
                .filter(l -> {
                    ReferenciaInsumo referencia = referencias.get(l);
                    if (referencia.codigo() == null || referencia.codigo().isBlank()) return false;
                    Optional<Long> usuario =
                            Optional.ofNullable(l.usuarioId()).or(() -> Optional.ofNullable(base.usuarioId));
                    InsumosDelProyecto insumos = visibles.computeIfAbsent(
                            usuario,
                            u -> new InsumosDelProyecto(
                                    null,
                                    List.of(),
                                    insumoRepository.listarPorRaizDeCodigo(Set.of(raiz), u.orElse(null)),
                                    activas,
                                    nombrados));
                    Busqueda buscado = Busqueda.de(referencia, insumo.tipo, insumos);
                    return Stream.concat(buscado.central().stream(), buscado.deFuera(insumos).stream())
                            .anyMatch(i -> i.id.equals(insumo.id));
                })
                .map(PlantillaApuRepository.Linea::plantillaId)
                .distinct()
                .count();
    }

    private ReferenciaInsumo referencia(PlantillaApuRepository.Linea linea) {
        try {
            return ReferenciaInsumo.leer(objectMapper.readTree(linea.json()));
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Línea de plantilla ilegible", e);
        }
    }

    private Set<Long> centralesActivas() {
        return baseInsumosRepository.listarCentralesActivas().stream()
                .map(b -> b.id)
                .collect(Collectors.toSet());
    }

    /**
     * El proyecto tiene ese código en otro insumo del mismo tipo, quizá el mismo renombrado: el usuario debe
     * saber que no se usó el suyo.
     */
    private static Optional<AdvertenciaPlantillaResponse> avisoDeCodigoDerivado(
            String codigo, Insumo usado, Optional<Insumo> conEseCodigo) {
        return conEseCodigo
                .filter(i -> i.tipo == usado.tipo)
                .map(i -> AdvertenciaPlantillaResponse.codigoDerivado(codigo, i, usado));
    }
}
