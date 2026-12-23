package ec.uce.propuestas.presupuesto.service;

import ec.uce.propuestas.apu.repository.ApuRepository;
import ec.uce.propuestas.apu.service.ApuCrudService;
import ec.uce.propuestas.common.ItemJerarquico;
import ec.uce.propuestas.common.ProblemaException;
import ec.uce.propuestas.presupuesto.dto.CapituloRaizComparacion;
import ec.uce.propuestas.presupuesto.dto.ComparacionItem;
import ec.uce.propuestas.presupuesto.dto.ComparacionVersionesResponse;
import ec.uce.propuestas.presupuesto.dto.PresupuestoVersionCrearRequest;
import ec.uce.propuestas.presupuesto.dto.PresupuestoVersionResponse;
import ec.uce.propuestas.presupuesto.entity.Capitulo;
import ec.uce.propuestas.presupuesto.entity.Presupuesto;
import ec.uce.propuestas.presupuesto.mapper.PresupuestoMapper;
import ec.uce.propuestas.presupuesto.repository.CapituloRepository;
import ec.uce.propuestas.presupuesto.repository.PresupuestoRepository;
import ec.uce.propuestas.proyecto.entity.Proyecto;
import ec.uce.propuestas.proyecto.repository.ProyectoRepository;
import ec.uce.propuestas.recalculo.RecalculoService;
import ec.uce.propuestas.usuario.audit.EventoLogActividad;
import ec.uce.propuestas.usuario.audit.service.LogActividadService;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Plan 024 (P-31) — capa de servicio del versionado del presupuesto.
 *
 * <p>Responsabilidades cubiertas por este plan:
 * <ul>
 *   <li>{@link #copiarVersion(UUID, UUID, PresupuestoVersionCrearRequest, Long)} —
 *       deep copy íntegro del origen: capítulos (con jerarquía), rubros, APUs
 *       (con sus 4 secciones y detalles), cronograma y actividad. Los insumos
 *       NO se copian — la base es del proyecto (DM §3). Una sola transacción:
 *       {@link CopiaDeVersion} copia las filas en bloque y
 *       {@link RecalculoService#recalcularVersionCompleta(Long)} confirma los
 *       importes (TC-P31-01).</li>
 *   <li>{@link #marcarVigente(UUID, Long)} — toggle transaccional de la
 *       bandera {@code es_vigente}: marca el presupuesto del path como
 *       vigente y desmarca cualquier otra vigente del mismo proyecto (la
 *       invariante «exactamente una vigente» la protege el índice único
 *       parcial {@code ux_presupuesto_vigente} de V001 §2.8; este servicio
 *       no introduce restricción nueva).</li>
 *   <li>{@link #eliminar(UUID, Long)} — borra físicamente el presupuesto si
 *       no es vigente (cascadea capítulos, rubros, APUs, secciones,
 *       detalles, cronograma, actividad por V001). Si es vigente, devuelve
 *       409 {@code version-vigente-protegida}.</li>
 *   <li>{@link #comparar(UUID, UUID, Long)} — devuelve totales lado a lado y
 *       desglose por capítulo raíz (sólo el primer nivel, ordenado por
 *       {@code item} ascendente). Rechaza self (400) y distinto proyecto
 *       (400).</li>
 * </ul>
 *
 * <p>Decisiones locked:
 * <ul>
 *   <li>Pessimistic lock por proyecto ({@code SELECT id FROM proyecto WHERE id =
 *       FOR UPDATE}) antes del INSERT evita que dos POSTs concurrentes
 *       elijan el mismo {@code version} (la UNIQUE {@code (proyecto_id,
 *       version)} de V001 protegería, pero se traduce en 500 sin este
 *       lock). La operación es data-access only (vive en
 *       {@code PresupuestoRepository#bloquearParaEditar}) — este servicio no
 *       modifica el módulo {@code proyecto}.</li>
 *   <li>El origen no se muta: ninguna asignación de campos de origen, ningún
 *       DELETE sobre filas del origen, ningún UPDATE de totales del origen.
 *       Las pruebas TC-P31-01 y TC-P31-04 verifican explícitamente que el
 *       origen permanece bit-a-bit intacto.</li>
 * </ul>
 */
@ApplicationScoped
public class VersionadoService {

    @Inject
    PresupuestoRepository presupuestoRepository;

    @Inject
    CapituloRepository capituloRepository;

    @Inject
    ApuRepository apuRepository;

    @Inject
    ApuCrudService apuCrudService;

    @Inject
    ProyectoRepository proyectoRepository;

    @Inject
    RecalculoService recalculoService;

    @Inject
    NumeracionRubros numeracionRubros;

    @Inject
    CopiaDeVersion copiaDeVersion;

    @Inject
    LogActividadService logActividadService;

    /**
     * Devuelve el EntityManager del contexto de persistencia actual reusando
     * el accessor de Panache. Se accede vía el repositorio de
     * presupuesto (patrón del módulo) en lugar de inyectar el EM directamente.
     */
    private jakarta.persistence.EntityManager em() {
        return presupuestoRepository.getEntityManager();
    }

    // ──────────────────────────────────────────────────────────────────────
    // POST /proyectos/{proyectoId}/presupuestos — copiar versión (deep copy)
    // ──────────────────────────────────────────────────────────────────────

    /**
     * Plan 024 — deep copy completo. Verifica owner del proyecto del path y
     * owner+proyecto del origen: ajeno al proyecto del path es 400
     * {@code validacion}; ajeno al caller es 404 {@code no-encontrado}.
     *
     * <p>El método entero corre en una transacción; si el deep copy o el
     * recálculo fallan, todo aborta (rollback del {@code INSERT} inicial,
     * del lock pesimista y de las inserciones cascadas).</p>
     */
    @Transactional
    public PresupuestoVersionResponse copiarVersion(
            UUID proyectoPublicId, UUID origenPublicId, PresupuestoVersionCrearRequest req, Long callerUsuarioId) {

        // Bloquea proyecto y origen antes de leer. El proyecto serializa «leer max(version) →
        // insertar nueva versión» (UNIQUE); el origen evita copiar un cronograma a medio editar.
        // Si otra petición borró la versión mientras tanto, es un 404 (plan 053).
        Presupuesto origen = bloquear(origenPublicId, callerUsuarioId);
        Proyecto proyecto = resolverProyecto(proyectoPublicId, callerUsuarioId);
        if (!origen.proyectoId.equals(proyecto.id)) {
            throw ProblemaException.validacion("El presupuesto origen debe pertenecer al mismo proyecto del path");
        }
        apuRepository
                .find("presupuestoId = ?1 and porcentajeIndirecto is not null", origen.id)
                .firstResultOptional()
                .ifPresent(a -> apuCrudService.validarOverrideIndividualHabilitado(origen.id, a.porcentajeIndirecto));

        Short maxVersion = presupuestoRepository.maxVersionDeProyecto(proyecto.id);
        short nuevaVersion = (short) (maxVersion == null ? 1 : maxVersion + 1);

        Presupuesto nuevo = new Presupuesto();
        nuevo.proyectoId = proyecto.id;
        nuevo.version = nuevaVersion;
        nuevo.esVigente = false;
        nuevo.origenId = origen.id;
        nuevo.notas = req.notas();
        nuevo.porcentajeIndirecto = origen.porcentajeIndirecto;
        nuevo.total = BigDecimal.ZERO;
        presupuestoRepository.persist(nuevo);
        em().flush();

        copiaDeVersion.copiar(origen.id, nuevo.id);
        // Un origen guardado con la numeración antigua se corrige en la copia (plan 049).
        numeracionRubros.renumerarPresupuesto(nuevo.id);

        // Los importes ya vienen copiados; el recálculo completo asegura que sean los de la regla vigente.
        recalculoService.recalcularVersionCompleta(nuevo.id);
        em().flush();
        em().clear();

        Presupuesto persistido = presupuestoRepository.findById(nuevo.id);
        if (persistido == null) {
            // No debería ocurrir — fue persistido arriba. Defensa de cinturón.
            throw ProblemaException.noEncontrado("Presupuesto no encontrado");
        }
        logActividadService.emitir(
                callerUsuarioId,
                EventoLogActividad.PRESUPUESTO_VERSION_CREADA,
                "presupuesto",
                persistido.publicId,
                Map.of("presupuestoOrigenId", origen.publicId, "versionNueva", persistido.version.intValue()));
        return PresupuestoMapper.toVersionResponse(persistido, origen.publicId);
    }

    // ──────────────────────────────────────────────────────────────────────
    // POST /presupuestos/{presupuestoId}/vigente
    // ──────────────────────────────────────────────────────────────────────

    /**
     * Plan 024 — marcar vigente. Idempotente (200 si ya estaba vigente).
     * Resuelve owner; bloquea atómicamente la fila; cualquier otra vigente
     * del mismo proyecto pasa a {@code es_vigente = false} antes de activar la
     * nueva. La invariante «una vigente por proyecto» la protege el índice
     * parcial único de V001 §2.8.
     */
    @Transactional
    public PresupuestoVersionResponse marcarVigente(UUID presupuestoPublicId, Long callerUsuarioId) {
        // El bloqueo del proyecto serializa todos los toggles, incluso cuando dos
        // peticiones concurrentes apuntan a versiones distintas.
        Presupuesto p = bloquear(presupuestoPublicId, callerUsuarioId);

        if (p.esVigente) {
            UUID origenId = resolverOrigenPublicId(p.origenId);
            return PresupuestoMapper.toVersionResponse(p, origenId);
        }

        UUID previamenteVigenteId = presupuestoRepository
                .findVigenteDeProyecto(p.proyectoId)
                .map(vigente -> vigente.publicId)
                .orElse(null);

        // 1) Desmarcar cualquier vigente del mismo proyecto.
        em().createNativeQuery("update presupuesto set es_vigente = false, updated_at = now() "
                        + "where proyecto_id = ?1 and es_vigente = true and id <> ?2")
                .setParameter(1, p.proyectoId)
                .setParameter(2, p.id)
                .executeUpdate();

        // 2) Marcar la nueva vigente.
        em().createNativeQuery("update presupuesto set es_vigente = true, updated_at = now() where id = ?1")
                .setParameter(1, p.id)
                .executeUpdate();
        em().flush();
        em().clear();

        Presupuesto persisted = presupuestoRepository.findById(p.id);
        if (persisted == null) {
            throw ProblemaException.noEncontrado("Presupuesto no encontrado");
        }
        UUID origenId = resolverOrigenPublicId(persisted.origenId);
        Map<String, Object> detalle = new LinkedHashMap<>();
        detalle.put("version", persisted.version.intValue());
        detalle.put("presupuestoPreviamenteVigenteId", previamenteVigenteId);
        logActividadService.emitir(
                callerUsuarioId,
                EventoLogActividad.PRESUPUESTO_VERSION_ACTIVADA,
                "presupuesto",
                persisted.publicId,
                detalle);
        return PresupuestoMapper.toVersionResponse(persisted, origenId);
    }

    // ──────────────────────────────────────────────────────────────────────
    // DELETE /presupuestos/{presupuestoId}
    // ──────────────────────────────────────────────────────────────────────

    /**
     * Plan 024 — borrar una versión no vigente. La vigente devuelve 409
     * {@code version-vigente-protegida}. La cascade de V001 barre lo demás; una
     * versión hermana permanece intacta.
     *
     * <p>Los capítulos, con sus rubros, salen primero: {@code rubro.apu_id} es RESTRICT y la cascade sigue
     * el orden en que se crearon las FK. {@code pg_dump} las recrea por nombre, con {@code apu} antes que
     * {@code capitulo}, y en una base restaurada no se podía borrar ninguna versión con rubros (plan 056).
     */
    @Transactional
    public void eliminar(UUID presupuestoPublicId, Long callerUsuarioId) {
        // Proyecto y presupuesto, como las demás rutas: sin esto se cruzaba con un recálculo (plan 053).
        Presupuesto p = bloquear(presupuestoPublicId, callerUsuarioId);

        if (p.esVigente) {
            throw ProblemaException.conflicto(
                    "version-vigente-protegida",
                    "La versión vigente no puede eliminarse; marque otra como vigente primero.");
        }

        for (String sql :
                List.of("delete from capitulo where presupuesto_id = ?1", "delete from presupuesto where id = ?1")) {
            em().createNativeQuery(sql).setParameter(1, p.id).executeUpdate();
        }
        em().flush();
        em().clear();
    }

    // ──────────────────────────────────────────────────────────────────────
    // GET /presupuestos/{presupuestoId}/comparar?con=<UUIDv7>
    // ──────────────────────────────────────────────────────────────────────

    /**
     * Plan 024 — comparar dos versiones. Rechaza self (400) y distinto
     * proyecto (400). Devuelve totales lado a lado y capítulos raíz ordenados
     * por {@code item} ascendente. Ajeno o inexistente devuelve 404.
     */
    @Transactional
    public ComparacionVersionesResponse comparar(UUID presupuestoPath, UUID presupuestoCon, Long callerUsuarioId) {
        if (presupuestoPath.equals(presupuestoCon)) {
            throw ProblemaException.validacion("No se puede comparar una versión consigo misma");
        }

        Presupuesto a = presupuestoRepository
                .findByPublicIdAndOwnerScope(presupuestoPath, callerUsuarioId)
                .orElseThrow(() -> ProblemaException.noEncontrado("Presupuesto no encontrado"));
        Presupuesto b = presupuestoRepository
                .findByPublicIdAndOwnerScope(presupuestoCon, callerUsuarioId)
                .orElseThrow(() -> ProblemaException.noEncontrado("Presupuesto no encontrado"));

        if (!a.proyectoId.equals(b.proyectoId)) {
            throw ProblemaException.validacion("Las versiones a comparar deben pertenecer al mismo proyecto");
        }

        return new ComparacionVersionesResponse(List.of(construirItem(a), construirItem(b)));
    }

    private ComparacionItem construirItem(Presupuesto p) {
        List<Capitulo> capitulos = capituloRepository.listarPorPresupuesto(p.id);
        List<Capitulo> raices = capitulos.stream()
                .filter(c -> c.parentId == null)
                .sorted(Comparator.comparing((Capitulo c) -> c.item, ItemJerarquico.ORDEN))
                .toList();
        List<CapituloRaizComparacion> porRaiz = new ArrayList<>(raices.size());
        for (Capitulo c : raices) {
            porRaiz.add(new CapituloRaizComparacion(c.item, c.descripcion, decimalScale6(c.total)));
        }
        return new ComparacionItem(p.publicId, p.version, decimalScale6(p.total), porRaiz);
    }

    /**
     * Helper local equivalente a {@code PresupuestoMapper.toDecimalString},
     * replicado aquí porque la utilidad es package-private del módulo
     * {@code presupuesto/mapper} (no se incluye en los surfaces editables
     * de este plan). Produce una cadena decimal a escala 6 con
     * {@code HALF_UP}, conservando ceros a la derecha para un shape estable.
     */
    private static String decimalScale6(BigDecimal value) {
        BigDecimal nonNull = value == null ? BigDecimal.ZERO : value;
        return nonNull.setScale(ESCALA, RoundingMode.HALF_UP).toPlainString();
    }

    /** Escala contractual P-30 (P-31 hereda la convención). */
    private static final int ESCALA = 6;

    // ──────────────────────────────────────────────────────────────────────
    // Helpers de resolución
    // ──────────────────────────────────────────────────────────────────────

    /**
     * Resuelve el proyecto del path (UUIDv7 + owner). Ajeno o inexistente →
     * 404.
     */
    private Proyecto resolverProyecto(UUID proyectoPublicId, Long callerUsuarioId) {
        return proyectoRepository
                .findByPublicIdAndOwnerScope(proyectoPublicId, callerUsuarioId)
                .orElseThrow(() -> ProblemaException.noEncontrado("Proyecto no encontrado"));
    }

    /** Bloquea proyecto y versión; 404 si es ajena, no existe o la acaban de borrar. */
    private Presupuesto bloquear(UUID presupuestoPublicId, Long callerUsuarioId) {
        return presupuestoRepository
                .bloquearParaEditar(presupuestoPublicId, callerUsuarioId)
                .orElseThrow(() -> ProblemaException.noEncontrado("Presupuesto no encontrado"));
    }

    /**
     * Resuelve el {@code publicId} UUIDv7 del presupuesto apuntado por el FK
     * interno {@code origenId}, o {@code null} si no hay origen o si la fila
     * fue borrada (cliente pudo borrar el origen — el contrato no rechaza el
     * caso para no perder la lectura del vigente). Usa
     * {@code findByIdOptional} para evitar NPE en filas inexistentes.
     */
    private UUID resolverOrigenPublicId(Long origenIdInterno) {
        if (origenIdInterno == null) {
            return null;
        }
        return presupuestoRepository
                .findByIdOptional(origenIdInterno)
                .map(o -> o.publicId)
                .orElse(null);
    }
}
