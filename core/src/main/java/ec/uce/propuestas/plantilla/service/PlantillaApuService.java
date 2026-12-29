package ec.uce.propuestas.plantilla.service;

import ec.uce.propuestas.apu.entity.Apu;
import ec.uce.propuestas.apu.entity.ApuDetalle;
import ec.uce.propuestas.apu.entity.ApuSeccion;
import ec.uce.propuestas.apu.repository.ApuDetalleRepository;
import ec.uce.propuestas.apu.repository.ApuRepository;
import ec.uce.propuestas.apu.repository.ApuSeccionRepository;
import ec.uce.propuestas.common.ProblemaException;
import ec.uce.propuestas.common.dto.Page;
import ec.uce.propuestas.motor.SeccionTipo;
import ec.uce.propuestas.plantilla.dto.AdvertenciaPlantillaResponse;
import ec.uce.propuestas.plantilla.dto.PlantillaApuCrearRequest;
import ec.uce.propuestas.plantilla.dto.PlantillaApuDetalleResponse;
import ec.uce.propuestas.plantilla.dto.PlantillaApuEditarRequest;
import ec.uce.propuestas.plantilla.dto.PlantillaApuResumenResponse;
import ec.uce.propuestas.plantilla.entity.PlantillaApu;
import ec.uce.propuestas.plantilla.repository.PlantillaApuRepository;
import ec.uce.propuestas.plantilla.repository.PlantillaApuRepository.Comparacion;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Plan 04 (P-26) — Servicio de plantillas APU. Cubre el ciclo:
 * listar/guardar/renombrar/eliminar/cargar. El snapshot JSONB se persiste
 * sin precios (writer price-free, DM §12) y se lee de forma tolerante
 * (campos extra de los snapshots antiguos se ignoran — Plan 04 §1, §N04 §B.4). La
 * autorización se aplica a nivel de servicio siguiendo el seam de
 * {@link PlantillaApuRepository#findByPublicIdAndOwnerScope}.
 *
 * <p><b>Reglas de visibilidad (Plan 04 §3):</b>
 * <ul>
 *   <li>{@code SISTEMA} — visible a todos los usuarios autenticados; <b>no
 *       editable, no eliminable</b> desde el seam USUARIO. PUT/DELETE sobre
 *       SISTEMA devuelven 404 (RNF-05 — no se filtra la existencia).</li>
 *   <li>{@code PERSONAL} — visible y editable sólo por su dueño. PUT/DELETE
 *       de una PERSONAL ajena devuelven 404.</li>
 * </ul>
 *
 * <p>La seam de carga (aplicar snapshot a un APU recién creado) es invocada
 * por {@code ApuCrudService.crear} cuando el body trae {@code plantillaId}.
 * La dependencia es unidireccional — {@code ApuCrudService} →
 * {@code PlantillaApuService} — para evitar ciclo.
 */
@ApplicationScoped
public class PlantillaApuService {

    @Inject
    PlantillaApuRepository plantillaApuRepository;

    @Inject
    ApuRepository apuRepository;

    @Inject
    ApuSeccionRepository seccionRepository;

    @Inject
    ApuDetalleRepository detalleRepository;

    @Inject
    SnapshotApuMapper snapshotApuMapper;

    @Inject
    ResolverInsumoPlantillaService resolverInsumoPlantilla;

    @Inject
    AltaEnBloque altaEnBloque;

    // =========================================================================
    // Listar (SISTEMA + propias)
    // =========================================================================

    /**
     * Lista plantillas visibles: SISTEMA + PERSONAL del caller. Orden estable
     * (SISTEMA primero, luego propias por nombre). El campo {@code q} aplica
     * filtro case-insensitive sobre {@code nombre} y {@code descripcionRubro}.
     */
    public List<PlantillaApuResumenResponse> listar(Long callerUsuarioId, String q) {
        List<PlantillaApu> sistema = plantillaApuRepository.listarPorTipo(PlantillaApu.Tipo.SISTEMA);
        List<PlantillaApu> propias =
                plantillaApuRepository.listarPorTipoYDuenno(PlantillaApu.Tipo.PERSONAL, callerUsuarioId);
        List<PlantillaApu> todas = new ArrayList<>();
        todas.addAll(sistema);
        todas.addAll(propias);
        if (q != null && !q.isBlank()) {
            String qLower = q.toLowerCase();
            todas.removeIf(p -> {
                String n = p.nombre == null ? "" : p.nombre.toLowerCase();
                String d = p.descripcionRubro == null ? "" : p.descripcionRubro.toLowerCase();
                return !n.contains(qLower) && !d.contains(qLower);
            });
        }
        return todas.stream().map(PlantillaApuResumenResponse::from).toList();
    }

    /** Hasta 255 caracteres sin partir una palabra. Si la primera ya es más larga, se parte. */
    private static final Pattern BUSQUEDA = Pattern.compile("(?s)^(?:.{0,255}(?![\\p{L}\\p{M}\\p{N}])|.{255})");

    /** Un guion sin palabra pegada, como en «Puerta - Incluye cerradura»: PostgreSQL excluiría la que sigue. */
    private static final Pattern GUION_SUELTO = Pattern.compile("(?<!\\S)-+(?!\\S)");

    /** Ante una letra. «10 -15» no: PostgreSQL guarda «-15» como un número y ya lo encuentra así. */
    private static final Pattern GUION_QUE_EXCLUYE = Pattern.compile("(?<!\\S)-+(?=\\p{L})");

    /**
     * Plan 001 — PostgreSQL FTS search with stable pagination and owner scope.
     *
     * <p>De un texto más largo se usa el comienzo (plan 062): los nombres de la biblioteca se cortan también en 255,
     * así que pegar entero el del documento la encuentra. Rechazarlo obligaría a recortarlo a mano.
     */
    public Page<PlantillaApuResumenResponse> buscar(
            Long callerUsuarioId, List<PlantillaApu.Tipo> tipos, String q, int page, int size) {
        if (q != null) {
            // Primero el corte: los nombres de la biblioteca están cortados contando sus guiones.
            q = comienzo(q.strip());
            // «Bomba 1 -motor…» es el nombre de una plantilla: pegado entero, su guion no excluye.
            Matcher excluye = GUION_QUE_EXCLUYE.matcher(q);
            if (excluye.find() && plantillaApuRepository.hayConNombre(q, callerUsuarioId)) q = excluye.replaceAll(" ");
            q = GUION_SUELTO.matcher(q).replaceAll(" ");
        }
        Comparacion comparacion = Comparacion.RAICES;
        long total = plantillaApuRepository.contarBusqueda(callerUsuarioId, tipos, q, comparacion);
        // Con un guion no: «-losas» ya no excluiría «losa».
        if (total == 0 && q != null && !q.contains("-")) {
            comparacion = Comparacion.LITERAL;
            total = plantillaApuRepository.contarBusqueda(callerUsuarioId, tipos, q, comparacion);
        }
        if (total == 0) return Page.of(List.of(), 0, page, size);
        List<PlantillaApuResumenResponse> items =
                plantillaApuRepository.buscar(callerUsuarioId, tipos, q, comparacion, page, size).stream()
                        .map(PlantillaApuResumenResponse::from)
                        .toList();
        return Page.of(items, total, page, size);
    }

    static String comienzo(String busqueda) {
        Matcher m = BUSQUEDA.matcher(busqueda);
        return m.find() ? m.group() : busqueda;
    }

    // =========================================================================
    // Detalle (lee snapshot y tolera campos extra de los snapshots antiguos)
    // =========================================================================

    /**
     * Devuelve el detalle de una plantilla respetando la autorización. Una
     * plantilla ajena PERSONAL o una inexistente devuelven 404 (RNF-05).
     */
    public PlantillaApuDetalleResponse detalle(UUID plantillaPublicId, Long callerUsuarioId) {
        PlantillaApu p = cargarPorOwner(plantillaPublicId, callerUsuarioId);
        return PlantillaApuDetalleResponse.from(p, snapshotApuMapper.parseJson(p.snapshotSecciones), List.of());
    }

    // =========================================================================
    // Renombrar (PUT /plantillas-apu/{id})
    // =========================================================================

    /**
     * Edita únicamente metadatos (nombre, descripcionRubro) — Plan 04 §7.
     * Devuelve 404 si la plantilla es ajena o es SISTEMA (SISTEMA es
     * read-only para usuarios; editar desde el seam USUARIO oculta la fila
     * — no se filtra existencia).
     */
    @Transactional
    public PlantillaApuResumenResponse editar(
            UUID plantillaPublicId, PlantillaApuEditarRequest req, Long callerUsuarioId) {
        if (req != null) req.validar();
        PlantillaApu p = cargarPorOwner(plantillaPublicId, callerUsuarioId);
        if (p.tipo == PlantillaApu.Tipo.SISTEMA) {
            throw ProblemaException.noEncontrado("Plantilla no encontrada");
        }
        if (req != null && req.nombrePresente()) {
            p.nombre = req.nombreOrNull().trim();
        }
        if (req != null && req.descripcionPresente()) {
            p.descripcionRubro = req.descripcionOrNull();
        }
        plantillaApuRepository.persist(p);
        return PlantillaApuResumenResponse.from(p);
    }

    // =========================================================================
    // Eliminar (DELETE /plantillas-apu/{id})
    // =========================================================================

    @Transactional
    public void eliminar(UUID plantillaPublicId, Long callerUsuarioId) {
        PlantillaApu p = cargarPorOwner(plantillaPublicId, callerUsuarioId);
        if (p.tipo == PlantillaApu.Tipo.SISTEMA) {
            throw ProblemaException.noEncontrado("Plantilla no encontrada");
        }
        plantillaApuRepository.delete(p);
    }

    // =========================================================================
    // Guardar desde APU (POST /apus/{id}/guardar-plantilla)
    // =========================================================================

    /**
     * Crea una plantilla PERSONAL a partir de un APU existente del caller.
     * El snapshot se construye sin precios efectivos (writer price-free —
     * Plan 04 §1): se preservan código, descripción y unidad del insumo, cantidad,
     * rendimiento, sección, orden y fila HM (o que no la tenía, plan 053).
     * Cargar la plantilla NUNCA arrastra un precio del APU origen — los precios
     * se recalculan desde la base del proyecto al aplicar.
     *
     * <p>Para filas con {@code insumoId} resuelto se persiste el código del
     * insumo. Las filas pendientes ({@code insumoId = null}) no guardan su
     * código: la descripción ocupa su lugar y se conserva la unidad
     * ({@link ReferenciaInsumo}).
     */
    @Transactional
    public PlantillaApuResumenResponse guardarDesdeApu(Long apuId, PlantillaApuCrearRequest req, Long callerUsuarioId) {
        if (req == null || req.nombre() == null || req.nombre().isBlank()) {
            throw ProblemaException.validacion("nombre es obligatorio");
        }
        if (req.nombre().length() > 200) {
            throw ProblemaException.validacion("nombre excede 200 caracteres");
        }
        Apu apu = apuRepository.findById(apuId);
        if (apu == null
                || apuRepository
                        .findByPublicIdAndOwnerScope(apu.publicId, callerUsuarioId)
                        .isEmpty()) {
            throw ProblemaException.noEncontrado("APU no encontrado");
        }
        String snapshot = serializarSnapshotDesdeApu(apu);

        PlantillaApu p = new PlantillaApu();
        p.nombre = req.nombre().trim();
        p.tipo = PlantillaApu.Tipo.PERSONAL;
        p.usuarioId = callerUsuarioId;
        p.descripcionRubro = req.descripcionRubro();
        p.unidad = apu.unidad;
        p.snapshotSecciones = snapshot;
        plantillaApuRepository.persist(p);
        plantillaApuRepository.getEntityManager().flush();
        return PlantillaApuResumenResponse.from(p);
    }

    /**
     * Plan 036 — seam compartido para construir el mismo snapshot price-free desde
     * los flujos PERSONAL y SISTEMA. La entidad APU ya debe estar autorizada por el
     * caller; este método solo serializa su estructura mediante el writer canónico.
     */
    public String serializarSnapshotDesdeApu(Apu apu) {
        List<SnapshotApuMapper.SnapshotBloque> bloques = construirSnapshotDesdeApu(apu);
        boolean sinHerramientaMenor = bloques.stream()
                .flatMap(b -> b.lineas().stream())
                .noneMatch(SnapshotApuMapper.SnapshotFila::esHerramientaMenor);
        return snapshotApuMapper.escribir(bloques, sinHerramientaMenor);
    }

    private List<SnapshotApuMapper.SnapshotBloque> construirSnapshotDesdeApu(Apu apu) {
        List<ApuSeccion> secciones = seccionRepository.listarDeApu(apu.id);
        secciones.sort(Comparator.comparingInt(s -> s.tipo.ordinal()));
        Map<Long, List<ApuDetalle>> detallesDe = new HashMap<>();
        for (ApuSeccion s : secciones) detallesDe.put(s.id, detalleRepository.listarDeSeccion(s.id));
        Function<ApuDetalle, ReferenciaInsumo> referencias = resolverInsumoPlantilla.referencias(
                detallesDe.values().stream().flatMap(List::stream).toList());
        List<SnapshotApuMapper.SnapshotBloque> out = new ArrayList<>();
        for (ApuSeccion s : secciones) {
            List<SnapshotApuMapper.SnapshotFila> filas = new ArrayList<>();
            for (ApuDetalle d : detallesDe.get(s.id)) {
                filas.add(
                        d.esHerramientaMenor
                                ? SnapshotApuMapper.SnapshotFila.herramientaMenor(
                                        s.tipo.name(), apu.porcentajeHerramientaMenor)
                                : SnapshotApuMapper.SnapshotFila.deInsumo(
                                        s.tipo.name(), referencias.apply(d), d.cantidad, d.rendimiento));
            }
            out.add(new SnapshotApuMapper.SnapshotBloque(s.tipo.name(), filas));
        }
        return out;
    }

    // =========================================================================
    // Cargar plantilla al crear APU (POST /presupuestos/{id}/apus plantillaId=…)
    // =========================================================================

    /** Las filas de una plantilla de APU ya leídas de su JSON. */
    public record FilasDePlantillaApu(List<SnapshotApuMapper.SnapshotFila> filas, boolean sinHerramientaMenor) {

        public Stream<ReferenciaInsumo> referencias() {
            return filas.stream().filter(f -> !f.esHerramientaMenor()).map(f -> f.insumo());
        }
    }

    public FilasDePlantillaApu leerFilas(PlantillaApu plantilla) {
        List<SnapshotApuMapper.SnapshotFila> filas = snapshotApuMapper.leer(plantilla.snapshotSecciones).stream()
                .flatMap(bloque -> bloque.lineas().stream().map(f -> f.enSeccion(bloque.tipo())))
                .toList();
        return new FilasDePlantillaApu(filas, snapshotApuMapper.sinHerramientaMenor(plantilla.snapshotSecciones));
    }

    /** El APU de un lote que sale de esta plantilla, sin guardar nada. */
    public ApuDePlantilla armar(
            String codigo,
            PlantillaApu plantilla,
            FilasDePlantillaApu origen,
            InsumosDelProyecto insumos,
            Set<AdvertenciaPlantillaResponse> advertencias) {
        return resolverInsumoPlantilla.armar(
                codigo,
                plantilla.descripcionRubro == null ? plantilla.nombre : plantilla.descripcionRubro,
                plantilla.unidad == null ? "u" : plantilla.unidad,
                origen.filas(),
                origen.sinHerramientaMenor(),
                insumos,
                advertencias);
    }

    /**
     * Aplica una plantilla a un APU recién creado, con sus cuatro secciones: sus filas sustituyen a la de
     * herramienta menor que trae todo APU nuevo ({@link ResolverInsumoPlantillaService#armar}). La que no
     * encuentra su insumo queda pendiente, con precio 0 (N04 §B.4).
     *
     * <p>Devuelve las advertencias; el caller decide el código HTTP (201 sin ellas, 200 con ellas) y ya
     * comprobó que puede usar la plantilla.
     */
    @Transactional
    public List<AdvertenciaPlantillaResponse> aplicarPlantilla(Apu apu, PlantillaApu plantilla) {
        Long proyectoId = apuRepository
                .proyectoDePresupuesto(apu.presupuestoId)
                .orElseThrow(() -> ProblemaException.noEncontrado("Presupuesto no encontrado"));
        FilasDePlantillaApu origen = leerFilas(plantilla);
        InsumosDelProyecto insumos = resolverInsumoPlantilla.leerInsumos(
                proyectoId, origen.referencias().toList());
        Set<AdvertenciaPlantillaResponse> advertencias = new LinkedHashSet<>();
        ApuDePlantilla armado = resolverInsumoPlantilla.armar(
                apu.codigo,
                apu.descripcion,
                apu.unidad,
                origen.filas(),
                origen.sinHerramientaMenor(),
                insumos,
                advertencias);
        altaEnBloque.guardarInsumos(insumos);

        Map<SeccionTipo, Long> secciones = new EnumMap<>(SeccionTipo.class);
        for (ApuSeccion s : seccionRepository.listarDeApu(apu.id)) secciones.put(s.tipo, s.id);
        for (ApuDetalle d : detalleRepository.listarPorSecciones(secciones.values())) detalleRepository.delete(d);
        apu.porcentajeHerramientaMenor = armado.porcentajeHerramientaMenor();
        for (ApuDePlantilla.Fila f : armado.filas()) {
            f.detalle().seccionId = secciones.get(f.seccion());
            f.detalle().insumoId = f.insumo() == null ? null : f.insumo().id;
            detalleRepository.persist(f.detalle());
        }
        return List.copyOf(advertencias);
    }

    // =========================================================================
    // Cargar por publicId con scope de owner (RNF-05)
    // =========================================================================

    public PlantillaApu cargarPorOwner(UUID plantillaPublicId, Long callerUsuarioId) {
        if (plantillaPublicId == null) {
            throw ProblemaException.noEncontrado("Plantilla no encontrada");
        }
        Optional<PlantillaApu> row =
                plantillaApuRepository.findByPublicIdAndOwnerScope(plantillaPublicId, callerUsuarioId);
        if (row.isEmpty()) {
            throw ProblemaException.noEncontrado("Plantilla no encontrada");
        }
        return row.get();
    }
}
