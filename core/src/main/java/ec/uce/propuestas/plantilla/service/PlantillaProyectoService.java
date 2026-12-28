package ec.uce.propuestas.plantilla.service;

import ec.uce.propuestas.apu.entity.Apu;
import ec.uce.propuestas.apu.entity.ApuDetalle;
import ec.uce.propuestas.apu.entity.ApuSeccion;
import ec.uce.propuestas.apu.repository.ApuDetalleRepository;
import ec.uce.propuestas.apu.repository.ApuSeccionRepository;
import ec.uce.propuestas.common.ItemJerarquico;
import ec.uce.propuestas.common.ProblemaException;
import ec.uce.propuestas.insumo.entity.Insumo;
import ec.uce.propuestas.insumo.repository.InsumoRepository;
import ec.uce.propuestas.insumo.service.BaseInsumosService;
import ec.uce.propuestas.plantilla.dto.AdvertenciaPlantillaResponse;
import ec.uce.propuestas.plantilla.dto.PlantillaProyectoResponse;
import ec.uce.propuestas.plantilla.dto.PlantillaProyectoResumenResponse;
import ec.uce.propuestas.plantilla.dto.ProyectoDesdePlantillaResponse;
import ec.uce.propuestas.plantilla.entity.PlantillaApu;
import ec.uce.propuestas.plantilla.entity.PlantillaProyecto;
import ec.uce.propuestas.plantilla.repository.PlantillaProyectoRepository;
import ec.uce.propuestas.presupuesto.entity.Presupuesto;
import ec.uce.propuestas.presupuesto.entity.Rubro;
import ec.uce.propuestas.presupuesto.repository.PresupuestoRepository;
import ec.uce.propuestas.presupuesto.service.NumeracionRubros;
import ec.uce.propuestas.proyecto.dto.ProyectoResponse;
import ec.uce.propuestas.proyecto.entity.EstadoProyecto;
import ec.uce.propuestas.proyecto.entity.ModoCodigoRubro;
import ec.uce.propuestas.proyecto.entity.ParametrosProyecto;
import ec.uce.propuestas.proyecto.entity.ParametrosSistema;
import ec.uce.propuestas.proyecto.entity.PlazoUnidad;
import ec.uce.propuestas.proyecto.entity.Proyecto;
import ec.uce.propuestas.proyecto.mapper.ProyectoMapper;
import ec.uce.propuestas.proyecto.repository.ParametrosProyectoRepository;
import ec.uce.propuestas.proyecto.repository.ParametrosSistemaRepository;
import ec.uce.propuestas.proyecto.repository.ProyectoRepository;
import ec.uce.propuestas.recalculo.RecalculoService;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Plan 06 (P-46, N04 §A8) — Servicio de plantillas de proyecto completas.
 *
 * <p>Cubre el ciclo:
 * <ul>
 *   <li>Listar/detalle — owner-scoped via {@code publicId + usuarioId}.</li>
 *   <li>Guardar desde proyecto — snapshot estructural backend-authored
 *       (recursivo, sin precios, sin IDs, sin cronograma/firmantes/log/history;
 *       reuse Plan 04 price-free). Incluye la cabecera reutilizable
 *       (codigo, descripcion, anio, fechaInicio, plazoEjecucion,
 *       plazoUnidad, direccionInstitucional, subdireccionInstitucional,
 *       tituloEt1, tituloEt2) — excluye IDs, owner, estado, logo,
 *       {@code nombreProyecto} (autoritativo del request al aplicar),
 *       lineage y timestamps.</li>
 *   <li>Eliminar — owner-to-404 (RNF-05). El borrado de la plantilla NO toca
 *       proyectos ya creados desde ella (FK
 *       {@code proyecto.plantilla_proyecto_origen_id} con
 *       {@code ON DELETE SET NULL}; V001).</li>
 *   <li>Aplicar a un nuevo proyecto — un solo agregado en una sola transacción:
 *       Proyecto (BORRADOR) + parámetros + Presupuesto v1 vigente + base
 *       PROYECTO + árbol de capítulos recursivo + rubros/APUs y filas APU
 *       (cantidad = 0 pendiente, sin cronograma/firmantes/actividades/log). La
 *       resolución de insumos reutiliza el seam
 *       {@link ResolverInsumoPlantillaService} de P-26 (PROYECTO → CENTRAL →
 *       PERSONAL → pendiente con override 0).</li>
 * </ul>
 *
 * <p><b>Cabecera y defaults (Plan 06 §1, N04 §A8):</b> si el snapshot trae
 * {@code cabecera}, sus campos se aplican al proyecto nuevo. Si el snapshot
 * no trae cabecera (caso backward-compatible de snapshots antiguos), el
 * servicio usa los defaults editables mínimos — anio actual, plazo 4 MES,
 * {@code direccionInstitucional} = "Pendiente de editar". El cliente edita el
 * resto después. Si el snapshot no trae {@code parametros}, los defaults del
 * singleton {@code ParametrosSistema} se usan para poblar todos los campos
 * no-nullables de {@code ParametrosProyecto} — sin esto, la fila creada
 * durante {@code aplicar} violaría los CHECK/NOT NULL de la tabla.
 *
 * <p><b>Autorización:</b> RNF-05 — todo acceso valida que la plantilla/proyecto
 * pertenezca al caller; cualquier fila ajena devuelve {@code 404 no-encontrado}
 * (no 403, para no filtrar existencia).
 */
@ApplicationScoped
public class PlantillaProyectoService {

    @Inject
    PlantillaProyectoRepository plantillaProyectoRepository;

    @Inject
    ProyectoRepository proyectoRepository;

    @Inject
    ParametrosProyectoRepository parametrosProyectoRepository;

    @Inject
    ParametrosSistemaRepository parametrosSistemaRepository;

    @Inject
    PresupuestoRepository presupuestoRepository;

    @Inject
    ApuSeccionRepository apuSeccionRepository;

    @Inject
    ApuDetalleRepository apuDetalleRepository;

    @Inject
    InsumoRepository insumoRepository;

    @Inject
    AltaEnBloque altaEnBloque;

    @Inject
    RecalculoService recalculoService;

    @Inject
    NumeracionRubros numeracionRubros;

    @Inject
    ResolverInsumoPlantillaService resolverInsumoPlantilla;

    @Inject
    BaseInsumosService baseInsumosService;

    @Inject
    SnapshotProyectoMapper snapshotProyectoMapper;

    // =========================================================================
    // Listar / detalle — owner-scoped via publicId (UUIDv7)
    // =========================================================================

    /**
     * Plan 044 — lista las plantillas visibles al caller: SISTEMA + sus
     * PERSONALES. {@code tipo} ({@code null} = ambas) filtra por segmento.
     */
    public List<PlantillaProyectoResumenResponse> listar(Long callerUsuarioId, PlantillaApu.Tipo tipo) {
        return plantillaProyectoRepository.listarVisibles(callerUsuarioId, tipo);
    }

    /** Plan 044 — SISTEMA es legible por todo usuario autenticado; PERSONAL ajena → 404. */
    public PlantillaProyectoResponse detalle(UUID plantillaPublicId, Long callerUsuarioId) {
        PlantillaProyecto p = cargarVisible(plantillaPublicId, callerUsuarioId);
        return PlantillaProyectoResponse.from(p, snapshotProyectoMapper.parseJson(p.snapshotEstructura));
    }

    // =========================================================================
    // Eliminar — owner-to-404
    // =========================================================================

    /**
     * Elimina la plantilla del caller. No afecta a proyectos ya creados desde
     * ella: la FK {@code proyecto.plantilla_proyecto_origen_id} tiene
     * {@code ON DELETE SET NULL} (V001), así que la línea de auditoría queda
     * nula y los proyectos persisten intactos.
     */
    @Transactional
    public void eliminar(UUID plantillaPublicId, Long callerUsuarioId) {
        // Una SISTEMA no tiene dueño, así que el lookup owner-scoped ya la
        // oculta: USUARIO no puede borrarla (404, igual que plantilla_apu).
        PlantillaProyecto p = cargarPorOwner(plantillaPublicId, callerUsuarioId);
        plantillaProyectoRepository.delete(p);
    }

    // =========================================================================
    // Guardar desde proyecto — snapshot estructural backend-authored
    // =========================================================================

    /**
     * Crea una plantilla PERSONAL del caller a partir del proyecto
     * {@code proyectoId} (debe pertenecer al caller; RNF-05 → 404 si no).
     *
     * <p>El snapshot es estructural, recursivo y price-free:
     * <ul>
     *   <li>Incluye la cabecera reutilizable (codigo, descripcion, anio,
     *       fechaInicio, plazoEjecucion, plazoUnidad,
     *       direccionInstitucional, subdireccionInstitucional, tituloEt1,
     *       tituloEt2), parámetros del proyecto (si existen), títulos ET
     *       (legacy, conservados por compatibilidad), árbol recursivo de
     *       capítulos (subcapítulos + rubros con su APU estructural
     *       embebido).</li>
     *   <li>NO incluye: precios efectivos, overrides, IDs de base/proyecto/
     *       rubro/cronograma/firmantes/log/history, cantidades de obra
     *       (rubros.cantidad), cronograma, actividades, firmantes, logo,
     *       owner ({@code usuarioId}), estado, nombre del proyecto
     *       (autoritativo del request al aplicar), lineage ni timestamps.</li>
     *   <li>Preserva coeficientes estructurales de APU (cantidad/rendimiento
     *       de filas APU) — NO son cantidades de obra.</li>
     * </ul>
     *
     * <p>El cliente sólo envía {@code nombre} y {@code descripcion?} — el
     * snapshot lo construye el backend a partir del estado actual del
     * proyecto. No se acepta snapshot JSON del cliente.
     */
    @Transactional
    public PlantillaProyectoResponse guardarDesdeProyecto(
            UUID proyectoPublicId, String nombre, String descripcion, Long callerUsuarioId) {
        if (nombre == null || nombre.isBlank()) {
            throw ProblemaException.validacion("nombre es obligatorio");
        }
        String nombreTrim = nombre.trim();
        if (nombreTrim.length() > 200) {
            throw ProblemaException.validacion("nombre excede 200 caracteres");
        }
        String descripcionNorm = descripcion == null ? null : (descripcion.isBlank() ? null : descripcion.trim());

        Proyecto proyecto = proyectoRepository
                .findByPublicIdAndOwnerScope(proyectoPublicId, callerUsuarioId)
                .orElseThrow(() -> ProblemaException.noEncontrado("Proyecto no encontrado"));

        SnapshotProyectoMapper.Snapshot snap = construirSnapshotDesdeProyecto(proyecto);

        PlantillaProyecto plantilla = new PlantillaProyecto();
        plantilla.tipo = PlantillaApu.Tipo.PERSONAL;
        plantilla.usuarioId = callerUsuarioId;
        plantilla.nombre = nombreTrim;
        plantilla.descripcion = descripcionNorm;
        plantilla.snapshotEstructura = snapshotProyectoMapper.escribir(snap);
        plantillaProyectoRepository.persist(plantilla);
        plantillaProyectoRepository.getEntityManager().flush();

        return PlantillaProyectoResponse.from(
                plantilla, snapshotProyectoMapper.parseJson(plantilla.snapshotEstructura));
    }

    /**
     * Plan 044 — alta administrativa de una plantilla SISTEMA desde cualquier
     * proyecto (mismo criterio que {@code PlantillaApuAdminService.crear}, que
     * acepta cualquier APU). Reutiliza el snapshot price-free de
     * {@link #guardarDesdeProyecto}: no hay una segunda forma de snapshot.
     */
    @Transactional
    public PlantillaProyecto crearSistemaDesdeProyecto(UUID proyectoPublicId, String nombre, String descripcion) {
        if (nombre == null || nombre.isBlank()) {
            throw ProblemaException.validacion("El nombre es obligatorio");
        }
        if (nombre.trim().length() > 200) {
            throw ProblemaException.validacion("nombre excede 200 caracteres");
        }
        Proyecto proyecto = proyectoRepository
                .find("publicId", proyectoPublicId)
                .firstResultOptional()
                .orElseThrow(() -> ProblemaException.validacion("El proyecto de origen no existe"));

        PlantillaProyecto plantilla = new PlantillaProyecto();
        plantilla.tipo = PlantillaApu.Tipo.SISTEMA;
        plantilla.usuarioId = null;
        plantilla.nombre = nombre.trim();
        plantilla.descripcion = descripcion == null || descripcion.isBlank() ? null : descripcion.trim();
        plantilla.snapshotEstructura = snapshotProyectoMapper.escribir(construirSnapshotDesdeProyecto(proyecto));
        plantillaProyectoRepository.persist(plantilla);
        plantillaProyectoRepository.getEntityManager().flush();
        return plantilla;
    }

    private SnapshotProyectoMapper.Snapshot construirSnapshotDesdeProyecto(Proyecto proyecto) {
        // Cabecera reutilizable — capturamos todos los campos estructurales del
        // proyecto que son seguros de replicar al aplicar. NO incluimos IDs,
        // owner, estado, logo, nombreProyecto (autoritativo del request), ni
        // lineage. Si el proyecto aún no tiene un campo rellenado, queda en
        // null y el servicio de aplicar decide si cae al default editable.
        SnapshotProyectoMapper.SnapshotCabecera snapCabecera = new SnapshotProyectoMapper.SnapshotCabecera(
                proyecto.codigo,
                proyecto.descripcion,
                proyecto.anio,
                proyecto.fechaInicio,
                proyecto.plazoEjecucion,
                proyecto.plazoUnidad == null ? null : proyecto.plazoUnidad.name(),
                proyecto.direccionInstitucional,
                proyecto.subdireccionInstitucional,
                proyecto.tituloEt1,
                proyecto.tituloEt2);

        // Parametros del proyecto (puede no existir aún → null en el snapshot;
        // aplicar usará los defaults del sistema).
        ParametrosProyecto params = parametrosProyectoRepository.findById(proyecto.id);
        SnapshotProyectoMapper.SnapshotParametros snapParams = params == null
                ? null
                : new SnapshotProyectoMapper.SnapshotParametros(
                        params.porcentajeHerramientaMenor,
                        params.porcentajeIndirecto,
                        params.iva,
                        params.moneda,
                        params.mostrarSeccionesVacias,
                        params.sufijosSeccionActivos,
                        params.mostrarSubtotalesSeccion,
                        params.mostrarSubtotalesPie,
                        params.mostrarNombreProyectoHeader,
                        params.enumerarApus,
                        params.mensajeFooter,
                        params.modoCodigoRubro == null ? null : params.modoCodigoRubro.name(),
                        params.reglaRedondeo());

        // Títulos ET legacy — la cabecera canónica ya los lleva; este bloque
        // se conserva por compatibilidad con snapshots previos (Plan 06 §1).
        SnapshotProyectoMapper.SnapshotTitulos snapTitulos =
                new SnapshotProyectoMapper.SnapshotTitulos(proyecto.tituloEt1, proyecto.tituloEt2);

        // Árbol recursivo de capítulos del presupuesto v1 vigente (única
        // operativa tras guardar; P-31 versiones diferidas).
        Presupuesto vigente =
                presupuestoRepository.findVigenteDeProyecto(proyecto.id).orElse(null);
        List<SnapshotProyectoMapper.SnapshotCapitulo> caps =
                vigente == null ? List.of() : construirCapitulosRecursivos(vigente.id);

        return new SnapshotProyectoMapper.Snapshot(snapCabecera, snapParams, snapTitulos, caps);
    }

    private List<SnapshotProyectoMapper.SnapshotCapitulo> construirCapitulosRecursivos(Long presupuestoId) {
        // Cargamos todos los capítulos del presupuesto y los indexamos por item.
        List<CapituloConPadre> rows = cargarCapitulos(presupuestoId);
        Map<Long, List<SnapshotProyectoMapper.SnapshotRubro>> rubrosPorCapitulo = cargarRubros(presupuestoId);
        Map<String, SnapshotProyectoMapper.SnapshotCapitulo> byItem = new java.util.LinkedHashMap<>();
        for (CapituloConPadre row : rows) {
            List<SnapshotProyectoMapper.SnapshotRubro> rubros = rubrosPorCapitulo.getOrDefault(row.id, List.of());
            SnapshotProyectoMapper.SnapshotCapitulo cap = new SnapshotProyectoMapper.SnapshotCapitulo(
                    row.item, row.descripcion, row.orden, row.parentItem, new ArrayList<>(), rubros);
            byItem.put(row.item, cap);
        }
        // Enlazamos hijos por parentItem.
        List<SnapshotProyectoMapper.SnapshotCapitulo> raices = new ArrayList<>();
        for (CapituloConPadre row : rows) {
            SnapshotProyectoMapper.SnapshotCapitulo cap = byItem.get(row.item);
            if (row.parentItem == null) {
                raices.add(cap);
            } else {
                SnapshotProyectoMapper.SnapshotCapitulo padre = byItem.get(row.parentItem);
                if (padre != null) {
                    padre.hijos().add(cap);
                } else {
                    raices.add(cap);
                }
            }
        }
        // Orden estable por item (natural, plan 023-A).
        raices.sort(Comparator.comparing(SnapshotProyectoMapper.SnapshotCapitulo::item, ItemJerarquico.ORDEN));
        for (SnapshotProyectoMapper.SnapshotCapitulo cap : raices) {
            ordenarRecursivo(cap);
        }
        return raices;
    }

    private static void ordenarRecursivo(SnapshotProyectoMapper.SnapshotCapitulo cap) {
        cap.hijos().sort(Comparator.comparing(SnapshotProyectoMapper.SnapshotCapitulo::item, ItemJerarquico.ORDEN));
        for (SnapshotProyectoMapper.SnapshotCapitulo h : cap.hijos()) {
            ordenarRecursivo(h);
        }
    }

    private List<CapituloConPadre> cargarCapitulos(Long presupuestoId) {
        // SQL nativo: capitulo/rubro no son entidades JPA en el árbol activo
        // (las relaciones capítulo/rubro se manipulan vía SQL; los seeds y los
        // resources CRUD usan el mismo patrón — ver
        // {@code PlantillaApuServiceTest#insertarPresupuesto}).
        @SuppressWarnings("unchecked")
        List<Object[]> rows = plantillaProyectoRepository
                .getEntityManager()
                .createNativeQuery("select c.id, c.item, c.descripcion, c.orden, "
                        + "(select p.item from capitulo p where p.id = c.parent_id) "
                        + "from capitulo c where c.presupuesto_id = :p order by c.item")
                .setParameter("p", presupuestoId)
                .getResultList();
        return rows.stream()
                .map(r -> new CapituloConPadre(
                        ((Number) r[0]).longValue(), (String) r[1], (String) r[2], ((Number) r[3]).intValue(), (String)
                                r[4]))
                .toList();
    }

    /** Rubros de la versión por capítulo, con las filas de sus APU leídas en bloque (plan 055). */
    private Map<Long, List<SnapshotProyectoMapper.SnapshotRubro>> cargarRubros(Long presupuestoId) {
        // Cada rubro referencia un APU (D-09 1:1). El snapshot captura los
        // coeficientes estructurales del APU (cantidad/rendimiento de filas
        // APU) — NO la cantidad de obra del rubro.
        // Cada rubro con su APU en la misma consulta: por separado podría faltar uno si alguien edita a la vez.
        List<Object[]> filasRubro = plantillaProyectoRepository
                .getEntityManager()
                .createQuery(
                        "select r, a from Rubro r, Apu a where a.id = r.apuId and a.presupuestoId = :p", Object[].class)
                .setParameter("p", presupuestoId)
                .getResultList();
        Map<Long, Apu> apus = filasRubro.stream().map(f -> (Apu) f[1]).collect(Collectors.toMap(a -> a.id, a -> a));
        Map<Long, List<SnapshotProyectoMapper.SnapshotFilaApu>> filasPorApu = cargarFilas(apus);
        Map<Long, List<SnapshotProyectoMapper.SnapshotRubro>> out = new HashMap<>();
        for (Object[] fila : filasRubro) {
            Rubro r = (Rubro) fila[0];
            Apu a = (Apu) fila[1];
            List<SnapshotProyectoMapper.SnapshotFilaApu> filas = filasPorApu.getOrDefault(a.id, List.of());
            out.computeIfAbsent(r.capituloId, id -> new ArrayList<>())
                    .add(new SnapshotProyectoMapper.SnapshotRubro(
                            r.item,
                            r.codigo,
                            r.descripcion,
                            r.unidad,
                            new SnapshotProyectoMapper.SnapshotApuEstructural(
                                    a.codigo,
                                    a.descripcion,
                                    a.unidad,
                                    filas,
                                    filas.stream()
                                            .noneMatch(SnapshotProyectoMapper.SnapshotFilaApu::esHerramientaMenor))));
        }
        for (List<SnapshotProyectoMapper.SnapshotRubro> rubros : out.values()) {
            rubros.sort(Comparator.comparing(SnapshotProyectoMapper.SnapshotRubro::item, ItemJerarquico.ORDEN));
        }
        return out;
    }

    private Map<Long, List<SnapshotProyectoMapper.SnapshotFilaApu>> cargarFilas(Map<Long, Apu> apus) {
        List<ApuSeccion> secciones = new ArrayList<>(apuSeccionRepository.listarPorApus(apus.keySet()));
        secciones.sort(Comparator.comparingInt(s -> s.tipo.ordinal()));
        Map<Long, List<ApuDetalle>> detalles =
                apuDetalleRepository
                        .listarPorSecciones(secciones.stream().map(s -> s.id).toList())
                        .stream()
                        .collect(Collectors.groupingBy(d -> d.seccionId));
        Set<Long> insumoIds = detalles.values().stream()
                .flatMap(List::stream)
                .map(d -> d.insumoId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<Long, Insumo> insumos =
                insumoRepository.listarPorIds(insumoIds).stream().collect(Collectors.toMap(i -> i.id, i -> i));
        Map<Long, List<SnapshotProyectoMapper.SnapshotFilaApu>> out = new HashMap<>();
        for (ApuSeccion s : secciones) {
            List<SnapshotProyectoMapper.SnapshotFilaApu> filas = out.computeIfAbsent(s.apuId, id -> new ArrayList<>());
            for (ApuDetalle d : detalles.getOrDefault(s.id, List.of())) {
                filas.add(
                        d.esHerramientaMenor
                                ? SnapshotProyectoMapper.SnapshotFilaApu.herramientaMenor(
                                        s.tipo.name(), apus.get(s.apuId).porcentajeHerramientaMenor)
                                : SnapshotProyectoMapper.SnapshotFilaApu.deInsumo(
                                        s.tipo.name(),
                                        ReferenciaInsumo.de(d, d.insumoId == null ? null : insumos.get(d.insumoId)),
                                        d.cantidad,
                                        d.rendimiento));
            }
        }
        return out;
    }

    private record CapituloConPadre(Long id, String item, String descripcion, int orden, String parentItem) {}

    // =========================================================================
    // Aplicar plantilla → nuevo proyecto (operación monolítica transaccional)
    // =========================================================================

    /**
     * Crea un nuevo proyecto del {@code callerUsuarioId} a partir de la
     * plantilla {@code plantillaPublicId}. El cliente sólo envía el
     * {@code nombreProyecto}; el resto lo construye el backend a partir del
     * snapshot estructural.
     *
     * <p>La operación es atómica: cualquier error intermedio deshace TODO el
     * agregado. NO se crean cronograma, firmantes, actividades, ni log
     * (PlantillaProyectoService no los modela — Plan 06 §1 "operational data").
     *
     * <p>Resultado:
     * <ol>
     *   <li>{@code Proyecto} BORRADOR (nuevo, ID y publicId distintos del
     *       origen), con {@code plantilla_proyecto_origen_id} para lineage. El
     *       {@code nombreProyecto} lo fija el cliente (request), NUNCA el
     *       snapshot — el snapshot puede traer codigo/descripcion/anio/etc.
     *       en {@code cabecera} pero no el nombre.</li>
     *   <li>Cabecera del proyecto: si el snapshot trae {@code cabecera}, se
     *       aplican sus campos (codigo, descripcion, anio, fechaInicio,
     *       plazoEjecucion, plazoUnidad, direccionInstitucional,
     *       subdireccionInstitucional, tituloEt1, tituloEt2). Si falta
     *       cabecera (caso backward-compatible de los snapshots antiguos), se usan los
     *       defaults editables mínimos — anio actual, plazo 4 MES,
     *       direccionInstitucional = "Pendiente de editar".</li>
     *   <li>{@code ParametrosProyecto} poblado primero con los defaults del
     *       singleton {@code ParametrosSistema} (todos los campos
     *       no-nullables), y luego con el overlay del snapshot si
     *       {@code parametros} está presente. Esto hace válida la fila
     *       incluso cuando el snapshot carece de parámetros (snapshots antiguos).</li>
     *   <li>Una base {@code BaseInsumos} PROYECTO del nuevo proyecto (vacía —
     *       los insumos se materializan al cargar APUs).</li>
     *   <li>Una versión de {@code Presupuesto} v1 vigente (NOTAS = "Plantilla …").</li>
     *   <li>Árbol recursivo de capítulos + rubros/APUs y filas APU
     *       reconstruidos. Los rubros arrancan con {@code cantidad = 0.000000}
     *       (pendiente; D-09 1:1) — V001 explícitamente permite
     *       {@code cantidad >= 0}, así que el INSERT nativo no bypasea
     *       ninguna CHECK: la fila entra bajo el dominio válido y el usuario
     *       la edita después a un valor {@code > 0}.</li>
     *   <li>APUs con sus 4 secciones canónicas y filas (HM + coeficientes).
     *       Resolución de insumos vía el seam P-26
     *       ({@link ResolverInsumoPlantillaService}): PROYECTO → CENTRAL →
     *       PERSONAL → pendiente con override 0. Las advertencias se
     *       acumulan y se devuelven.</li>
     * </ol>
     *
     * <p>Rollback: la operación completa vive dentro de un solo
     * {@code @Transactional} — un fallo intermedio deshace TODO. Las
     * asignaciones de FK entre entidades del agregado usan sólo BIGINTs
     * internos nuevos, así que no hay riesgo de "medio agregado" visible.
     *
     * <p>Owner mismatch → 404 (RNF-05).
     */
    @Transactional
    public ProyectoDesdePlantillaResponse aplicar(UUID plantillaPublicId, String nombreProyecto, Long callerUsuarioId) {
        if (nombreProyecto == null || nombreProyecto.isBlank()) {
            throw ProblemaException.validacion("nombre es obligatorio");
        }
        if (nombreProyecto.length() > 200) {
            throw ProblemaException.validacion("nombre excede 200 caracteres");
        }
        PlantillaProyecto plantilla = cargarVisible(plantillaPublicId, callerUsuarioId);
        SnapshotProyectoMapper.Snapshot snap = snapshotProyectoMapper.leer(plantilla.snapshotEstructura);

        // 1) Proyecto nuevo BORRADOR (cabecera del snapshot + nombre del request).
        SnapshotProyectoMapper.SnapshotCabecera cab = snap.cabecera();
        Proyecto nuevo = new Proyecto();
        nuevo.usuarioId = callerUsuarioId;
        nuevo.nombreProyecto = nombreProyecto.trim();
        // Cabecera: si está presente, replica los campos seguros del snapshot;
        // si falta (snapshot antiguo), cae a los defaults editables.
        nuevo.codigo = cab == null ? null : cab.codigo();
        nuevo.descripcion = cab == null ? null : cab.descripcion();
        nuevo.anio = cab != null && cab.anio() != null
                ? cab.anio()
                : (short) LocalDate.now().getYear();
        nuevo.fechaInicio = cab == null ? null : cab.fechaInicio();
        nuevo.plazoEjecucion = cab != null && cab.plazoEjecucion() != null ? cab.plazoEjecucion() : (short) 4;
        nuevo.plazoUnidad = cab != null && cab.plazoUnidad() != null
                ? PlazoUnidad.valueOf(cab.plazoUnidad().toUpperCase())
                : PlazoUnidad.MES;
        nuevo.direccionInstitucional = cab != null && cab.direccionInstitucional() != null
                ? cab.direccionInstitucional()
                : "Pendiente de editar";
        nuevo.subdireccionInstitucional = cab == null ? null : cab.subdireccionInstitucional();
        nuevo.tituloEt1 = cab == null ? null : cab.tituloEt1();
        nuevo.tituloEt2 = cab == null ? null : cab.tituloEt2();
        nuevo.estado = EstadoProyecto.BORRADOR;
        nuevo.plantillaProyectoOrigenId = plantilla.id;
        proyectoRepository.persist(nuevo);
        proyectoRepository.getEntityManager().flush();

        // 2) Parámetros del proyecto: defaults del sistema + overlay del snapshot.
        aplicarParametros(nuevo.id, snap.parametros());

        // 3) Base PROYECTO del nuevo proyecto (vacía — los insumos se copian al cargar APUs).
        baseInsumosService.asegurarBaseProyecto(nuevo.id);

        // 4) Presupuesto v1 vigente (única versión operativa al aplicar).
        Presupuesto presupuesto = new Presupuesto();
        presupuesto.proyectoId = nuevo.id;
        presupuesto.version = (short) 1;
        presupuesto.esVigente = true;
        presupuesto.total = BigDecimal.ZERO;
        presupuesto.notas = "Plantilla '" + plantilla.nombre + "' aplicada";
        presupuestoRepository.persist(presupuesto);
        presupuestoRepository.getEntityManager().flush();

        // 5) Árbol de capítulos, APUs con sus filas y rubros: se arma en memoria y se guarda tabla por tabla.
        Contenido contenido = new Contenido(new ArrayList<>(), new ArrayList<>(), new ArrayList<>());
        for (SnapshotProyectoMapper.SnapshotCapitulo cap : capitulosDe(snap)) recorrer(cap, null, contenido);
        InsumosDelProyecto insumos = resolverInsumoPlantilla.leerInsumos(
                nuevo.id,
                contenido.apus().stream()
                        .flatMap(a -> a.filas().stream())
                        .filter(f -> !f.esHerramientaMenor())
                        .map(SnapshotProyectoMapper.SnapshotFilaApu::insumo)
                        .toList());
        // Una advertencia por insumo, aunque se repita en miles de filas.
        Set<AdvertenciaPlantillaResponse> advertencias = new LinkedHashSet<>();
        List<ApuDePlantilla> apus = contenido.apus().stream()
                .map(a -> resolverInsumoPlantilla.armar(
                        a.codigo(),
                        a.descripcion() == null ? "(sin descripción)" : a.descripcion(),
                        a.unidad() == null ? "u" : a.unidad(),
                        a.filas(),
                        a.sinHerramientaMenor(),
                        insumos,
                        advertencias))
                .toList();
        altaEnBloque.guardarCapitulos(presupuesto.id, contenido.capitulos());
        altaEnBloque.guardar(presupuesto.id, insumos, apus);
        altaEnBloque.guardarRubros(presupuesto.id, contenido.rubros());

        // Una plantilla guardada con la numeración antigua se corrige al aplicarla (plan 049).
        numeracionRubros.renumerarPresupuesto(presupuesto.id);

        // 6) Costos de los APUs, precios de los rubros y totales, en un solo recálculo.
        recalculoService.recalcularVersionCompleta(presupuesto.id);

        // 7) Asegurar que el response se construye con el proyecto persistido.
        ProyectoResponse resp = ProyectoMapper.toResponse(nuevo);
        return new ProyectoDesdePlantillaResponse(resp, List.copyOf(advertencias));
    }

    /**
     * Puebla {@code ParametrosProyecto} con los defaults del singleton
     * {@code ParametrosSistema} (todos los campos no-nullables) y aplica el
     * overlay de los valores del snapshot cuando están presentes. Esto
     * garantiza que la fila resultante satisfaga los CHECK/NOT NULL de la
     * tabla, incluso cuando el snapshot carece del bloque {@code parametros}
     * (caso backward-compatible de un snapshot antiguo).
     */
    private void aplicarParametros(Long proyectoId, SnapshotProyectoMapper.SnapshotParametros snapParams) {
        ParametrosProyecto p = parametrosProyectoRepository.findById(proyectoId);
        if (p == null) {
            p = new ParametrosProyecto();
            p.proyectoId = proyectoId;
        }
        ParametrosSistema sistema = parametrosSistemaRepository.findById((short) 1);
        if (sistema != null) {
            // Defaults del sistema — fuente autoritativa de los defaults
            // (idéntica a ParametrosProyectoService#obtenerOCrear).
            p.porcentajeHerramientaMenor = sistema.porcentajeHerramientaMenor;
            p.porcentajeIndirecto = sistema.porcentajeIndirecto;
            p.iva = sistema.iva;
            p.moneda = sistema.moneda;
            p.mostrarSeccionesVacias = sistema.mostrarSeccionesVacias;
            p.sufijosSeccionActivos = sistema.sufijosSeccionActivos;
            p.mostrarSubtotalesSeccion = sistema.mostrarSubtotalesSeccion;
            p.mostrarSubtotalesPie = sistema.mostrarSubtotalesPie;
            p.mostrarNombreProyectoHeader = sistema.mostrarNombreProyectoHeader;
            p.enumerarApus = sistema.enumerarApus;
            p.mensajeFooter = sistema.mensajeFooter;
            p.modoCodigoRubro = sistema.modoCodigoRubro;
        }
        // Overlay del snapshot — los valores presentes en el snapshot ganan
        // sobre los defaults del sistema (no nulos).
        if (snapParams != null) {
            if (snapParams.porcentajeHerramientaMenor() != null) {
                p.porcentajeHerramientaMenor = snapParams.porcentajeHerramientaMenor();
            }
            if (snapParams.porcentajeIndirecto() != null) {
                p.porcentajeIndirecto = snapParams.porcentajeIndirecto();
            }
            if (snapParams.iva() != null) p.iva = snapParams.iva();
            if (snapParams.moneda() != null) p.moneda = snapParams.moneda();
            if (snapParams.mostrarSeccionesVacias() != null)
                p.mostrarSeccionesVacias = snapParams.mostrarSeccionesVacias();
            if (snapParams.sufijosSeccionActivos() != null)
                p.sufijosSeccionActivos = snapParams.sufijosSeccionActivos();
            if (snapParams.mostrarSubtotalesSeccion() != null)
                p.mostrarSubtotalesSeccion = snapParams.mostrarSubtotalesSeccion();
            if (snapParams.mostrarSubtotalesPie() != null) p.mostrarSubtotalesPie = snapParams.mostrarSubtotalesPie();
            if (snapParams.mostrarNombreProyectoHeader() != null) {
                p.mostrarNombreProyectoHeader = snapParams.mostrarNombreProyectoHeader();
            }
            if (snapParams.enumerarApus() != null) p.enumerarApus = snapParams.enumerarApus();
            if (snapParams.mensajeFooter() != null) p.mensajeFooter = snapParams.mensajeFooter();
            if (snapParams.modoCodigoRubro() != null) {
                p.modoCodigoRubro =
                        ModoCodigoRubro.valueOf(snapParams.modoCodigoRubro().toUpperCase());
            }
        }
        if (snapParams != null && snapParams.reglaRedondeo() != null) {
            p.aplicarReglaRedondeo(snapParams.reglaRedondeo());
        }
        parametrosProyectoRepository.persist(p);
    }

    /** Lo que trae el snapshot, en el orden en que se guarda. */
    private record Contenido(
            List<AltaEnBloque.CapituloNuevo> capitulos,
            List<SnapshotProyectoMapper.SnapshotApuEstructural> apus,
            List<AltaEnBloque.RubroNuevo> rubros) {}

    private static List<SnapshotProyectoMapper.SnapshotCapitulo> capitulosDe(SnapshotProyectoMapper.Snapshot snap) {
        return snap.capitulos() == null ? List.of() : snap.capitulos();
    }

    private static void recorrer(SnapshotProyectoMapper.SnapshotCapitulo cap, String itemPadre, Contenido contenido) {
        // El snapshot mínimo antiguo trae capítulos sin descripción (columna NOT NULL).
        String descripcion =
                cap.descripcion() == null || cap.descripcion().isBlank() ? "(sin descripción)" : cap.descripcion();
        contenido.capitulos().add(new AltaEnBloque.CapituloNuevo(cap.item(), itemPadre, descripcion, cap.orden()));
        if (cap.rubros() != null) {
            for (SnapshotProyectoMapper.SnapshotRubro r : cap.rubros()) {
                if (r.apu() == null || r.apu().codigo() == null) continue;
                contenido.apus().add(r.apu());
                contenido
                        .rubros()
                        .add(new AltaEnBloque.RubroNuevo(
                                cap.item(),
                                r.apu().codigo(),
                                r.item(),
                                r.codigo(),
                                r.descripcion(),
                                r.unidad() == null ? "u" : r.unidad()));
            }
        }
        if (cap.hijos() != null) {
            for (SnapshotProyectoMapper.SnapshotCapitulo h : cap.hijos()) recorrer(h, cap.item(), contenido);
        }
    }

    // =========================================================================
    // Lookup owner-scoped (RNF-05)
    // =========================================================================

    private PlantillaProyecto cargarPorOwner(UUID plantillaPublicId, Long callerUsuarioId) {
        if (plantillaPublicId == null) {
            throw ProblemaException.noEncontrado("Plantilla de proyecto no encontrada");
        }
        Optional<PlantillaProyecto> row =
                plantillaProyectoRepository.findByPublicIdAndOwnerScope(plantillaPublicId, callerUsuarioId);
        if (row.isEmpty()) {
            throw ProblemaException.noEncontrado("Plantilla de proyecto no encontrada");
        }
        return row.get();
    }

    /** Plan 044 — SISTEMA o PERSONAL propia; cualquier otra fila → 404 (RNF-05). */
    private PlantillaProyecto cargarVisible(UUID plantillaPublicId, Long callerUsuarioId) {
        if (plantillaPublicId == null) {
            throw ProblemaException.noEncontrado("Plantilla de proyecto no encontrada");
        }
        return plantillaProyectoRepository
                .findVisibleByPublicId(plantillaPublicId, callerUsuarioId)
                .orElseThrow(() -> ProblemaException.noEncontrado("Plantilla de proyecto no encontrada"));
    }
}
