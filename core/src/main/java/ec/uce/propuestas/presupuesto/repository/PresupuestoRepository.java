package ec.uce.propuestas.presupuesto.repository;

import ec.uce.propuestas.presupuesto.entity.Presupuesto;
import io.quarkus.hibernate.orm.panache.PanacheRepositoryBase;
import io.quarkus.panache.common.Parameters;
import jakarta.enterprise.context.ApplicationScoped;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@ApplicationScoped
public class PresupuestoRepository implements PanacheRepositoryBase<Presupuesto, Long> {

    /**
     * WU-03 — Resolución por {@code public_id} (UUIDv7) con scope de owner. Travesía owner:
     * Presupuesto → Proyecto → caller. Cualquier fila de un proyecto ajeno devuelve
     * {@link Optional#empty()} (mapeo a 404 — nunca 403). El {@code public_id} nunca se
     * usa como FK ni como grant de autorización.
     */
    public Optional<Presupuesto> findByPublicIdAndOwnerScope(UUID publicId, Long callerUsuarioId) {
        return getEntityManager()
                .createQuery(
                        "select p from Presupuesto p, Proyecto pr "
                                + "where p.publicId = :publicId and p.proyectoId = pr.id "
                                + "and pr.usuarioId = :caller",
                        Presupuesto.class)
                .setParameter("publicId", publicId)
                .setParameter("caller", callerUsuarioId)
                .getResultList()
                .stream()
                .findFirst();
    }

    /** Variante con proyecto resuelto (sigue siendo owner-scoped). */
    public Optional<Presupuesto> findByPublicIdAndProyecto(Long proyectoId, UUID publicId, Long callerUsuarioId) {
        return getEntityManager()
                .createQuery(
                        "select p from Presupuesto p, Proyecto pr "
                                + "where p.publicId = :publicId and p.proyectoId = pr.id "
                                + "and pr.id = :proyectoId and pr.usuarioId = :caller",
                        Presupuesto.class)
                .setParameter("publicId", publicId)
                .setParameter("proyectoId", proyectoId)
                .setParameter("caller", callerUsuarioId)
                .getResultList()
                .stream()
                .findFirst();
    }

    public Optional<Presupuesto> findVigenteDeProyecto(Long proyectoId) {
        return find("proyectoId = :proyectoId and esVigente = true", Parameters.with("proyectoId", proyectoId))
                .firstResultOptional();
    }

    /**
     * Plan 021 — devuelve todas las versiones de un proyecto ordenadas por
     * {@code version} descendente (la más reciente primero). Sin paginación
     * (la práctica IESS muestra ≤ 5–10 versiones por proyecto; STOP (D) del plan
     * si se supera la marca de 200 versiones — no se introduce paginación).
     */
    public List<Presupuesto> listarVersiones(Long proyectoId) {
        return find("proyectoId = :proyectoId order by version desc", Parameters.with("proyectoId", proyectoId))
                .list();
    }

    // ──────────────────────────────────────────────────────────────────────
    // Plan 024 (P-31) — versionado, vigente única y comparación
    // ──────────────────────────────────────────────────────────────────────

    /**
     * Plan 024 — versión mayor registrada para el proyecto, o {@code null} si
     * el proyecto todavía no tiene ninguna versión. SQL nativo con
     * {@code LIMIT 1} para no cargar la lista completa (la práctica IESS
     * mantiene ≤ 5–10 versiones por proyecto).
     */
    public Short maxVersionDeProyecto(Long proyectoId) {
        Object value = getEntityManager()
                .createNativeQuery("select max(version) from presupuesto where proyecto_id = ?1")
                .setParameter(1, proyectoId)
                .getSingleResult();
        if (value == null) {
            return null;
        }
        return ((Number) value).shortValue();
    }

    /**
     * Plan 024 — bloqueo pesimista de la fila del proyecto
     * ({@code SELECT id FROM proyecto WHERE id = ?1 FOR UPDATE}) para
     * serializar la sección crítica «leer max(version) → insertar nueva
     * versión» del deep copy y evitar que dos POSTs concurrentes del mismo
     * proyecto elijan el mismo {@code version}. Sin esta guarda, dos
     * inserciones simultáneas podrían ambas computar {@code max + 1} y
     * chocar con el índice único {@code UNIQUE (proyecto_id, version)}
     * (V001 §2.8). La operación es data-access only y vive en este módulo
     * ({@code presupuesto/repository}) sin necesidad de modificar
     * {@code proyecto/*}.
     */
    public void lockProyectoRow(Long proyectoId) {
        getEntityManager()
                .createNativeQuery("select id from proyecto where id = ?1 for update")
                .setParameter(1, proyectoId)
                .getSingleResult();
    }

    // ──────────────────────────────────────────────────────────────────────
    // Plan 028 (P-33) — sección crítica del alta/configuración de cronograma
    // ──────────────────────────────────────────────────────────────────────

    /**
     * Plan 028 — bloqueo pesimista de la fila del presupuesto
     * ({@code SELECT id FROM presupuesto WHERE id = ?1 FOR UPDATE}) para
     * serializar «comprobar 1:1 → insertar cronograma» y la revalidación de
     * una reconfiguración. La fila del cronograma no sirve como lock en el
     * alta porque todavía no existe; la {@code UNIQUE (presupuesto_id)} de
     * V001 §2.13 sigue siendo la defensa final. Data-access only: no cambia
     * {@link #findIntegridadDeRubros(Long)} ni el módulo
     * {@code proyecto}.
     */
    public void lockPresupuestoRow(Long presupuestoId) {
        getEntityManager()
                .createNativeQuery("select id from presupuesto where id = ?1 for update")
                .setParameter(1, presupuestoId)
                .getSingleResult();
    }

    /**
     * Plan 031 (P-37, audit closure) — variante owner-scoped del bloqueo
     * pesimista. Resuelve primero por {@code publicId} (UUIDv7) cruzando
     * {@code presupuesto → proyecto → caller}; si la fila no pertenece al
     * caller devuelve {@link Optional#empty()} (404 — nunca 403 ni 500). Si
     * pertenece al caller, adquiere el lock pesimista de esa fila y devuelve
     * la entidad administrada. Cierra la grieta «owner-check / lock deletion
     * race» del audit: el caller puede borrar el presupuesto entre el
     * {@code findByPublicIdAndOwnerScope} y el {@code lockPresupuestoRow} y,
     * sin este helper, el bloqueo tira {@code NoResultException} → 500.
     *
     * <p>Operación data-access only — vive en el repository del módulo
     * {@code presupuesto} y NO se acopla al módulo {@code cronograma}.</p>
     */
    public Optional<Presupuesto> findByPublicIdOwnerScopeForUpdate(UUID publicId, Long callerUsuarioId) {
        Optional<Presupuesto> hit = findByPublicIdAndOwnerScope(publicId, callerUsuarioId);
        if (hit.isEmpty()) {
            return Optional.empty();
        }
        Presupuesto presupuesto = hit.get();
        // SELECT ... FOR UPDATE: si la fila fue borrada por otra tx entre
        // el findByPublicIdAndOwnerScope y este lock, getSingleResult()
        // tira NoResultException → mapeamos a empty (404) para no exponer 500.
        try {
            getEntityManager()
                    .createNativeQuery("select id from presupuesto where id = ?1 for update")
                    .setParameter(1, presupuesto.id)
                    .getSingleResult();
        } catch (jakarta.persistence.NoResultException nre) {
            return Optional.empty();
        }
        getEntityManager().refresh(presupuesto);
        return Optional.of(presupuesto);
    }

    /**
     * H-7.1 — para mutar el árbol de un presupuesto: bloquea la fila del proyecto y después la del
     * presupuesto, el mismo orden que usan el recálculo del proyecto y las altas de APU. Debe llamarse
     * antes de leer capítulos o rubros. Sin esto, dos ediciones simultáneas se bloqueaban entre sí (500)
     * o dejaban un total calculado con datos anteriores. Ajeno o inexistente → vacío (404).
     */
    public Optional<Presupuesto> bloquearParaEditar(UUID publicId, Long callerUsuarioId) {
        Optional<Presupuesto> hit = findByPublicIdAndOwnerScope(publicId, callerUsuarioId);
        if (hit.isEmpty()) {
            return Optional.empty();
        }
        try {
            lockProyectoRow(hit.get().proyectoId);
        } catch (jakarta.persistence.NoResultException nre) {
            return Optional.empty();
        }
        return findByPublicIdOwnerScopeForUpdate(publicId, callerUsuarioId);
    }

    // ──────────────────────────────────────────────────────────────────────
    // Plan 025 (P-32) — validación de integridad: cobertura por cronograma
    // ──────────────────────────────────────────────────────────────────────

    /**
     * Defectos de un rubro que no se ven en su propia fila. {@code cubierto}: tiene actividad.
     * {@code conFilasPendientes}: su APU tiene alguna fila sin insumo y sin precio propio.
     */
    public record RubroIntegridad(Long rubroId, boolean cubierto, boolean conFilasPendientes) {}

    /**
     * Plan 025 y H-4.2 — una sola consulta con la cobertura y las filas pendientes de cada rubro
     * del presupuesto (IDs internos {@code BIGINT}).
     *
     * <p>Cobertura: solo cuenta una actividad cuyo cronograma pertenece al MISMO presupuesto; un
     * rubro vinculado a una actividad de otra versión no queda cubierto (TC-P32-12). Se usa SQL
     * nativo para no introducir las entidades {@code Actividad}/{@code Cronograma} en este módulo.</p>
     *
     * <p>Filas pendientes: las que deja una plantilla cuando el insumo no existe en el proyecto.
     * Valen 0 y dejan el precio unitario del rubro por debajo del costo real.</p>
     */
    @SuppressWarnings("unchecked")
    public List<RubroIntegridad> findIntegridadDeRubros(Long presupuestoId) {
        List<Object[]> filas = getEntityManager()
                .createNativeQuery("select r.id, "
                        + "exists (select 1 from actividad a join cronograma cr on cr.id = a.cronograma_id "
                        + "  where a.rubro_id = r.id and cr.presupuesto_id = c.presupuesto_id), "
                        + "exists (select 1 from apu_seccion s join apu_detalle d on d.seccion_id = s.id "
                        + "  where s.apu_id = r.apu_id and not d.es_herramienta_menor and d.insumo_id is null "
                        + "  and coalesce(case when s.tipo in ('EQUIPO', 'MANO_OBRA') then d.tarifa_jornal "
                        + "    else d.precio_unitario_tarifa end, 0) = 0) "
                        + "from rubro r join capitulo c on c.id = r.capitulo_id "
                        + "where c.presupuesto_id = ?1")
                .setParameter(1, presupuestoId)
                .getResultList();
        return filas.stream()
                .map(f -> new RubroIntegridad(((Number) f[0]).longValue(), (Boolean) f[1], (Boolean) f[2]))
                .toList();
    }
}
