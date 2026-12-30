package ec.uce.propuestas.insumo.repository;

import ec.uce.propuestas.apu.entity.ApuDetalle;
import ec.uce.propuestas.insumo.entity.Insumo;
import ec.uce.propuestas.insumo.entity.TipoBase;
import ec.uce.propuestas.insumo.entity.TipoInsumo;
import ec.uce.propuestas.motor.SeccionTipo;
import io.quarkus.hibernate.orm.panache.PanacheRepositoryBase;
import io.quarkus.panache.common.Page;
import io.quarkus.panache.common.Parameters;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.hibernate.Session;

/** Acceso a {@code insumo}. Reglas de negocio en los services. */
@ApplicationScoped
public class InsumoRepository implements PanacheRepositoryBase<Insumo, Long> {

    public List<Insumo> listarPorIds(Collection<Long> ids) {
        return ids.isEmpty() ? List.of() : find("id in ?1", ids).list();
    }

    public Optional<Insumo> findByBaseYcodigo(Long baseId, String codigo) {
        return find(
                        "baseId = :baseId and codigo = :codigo",
                        Parameters.with("baseId", baseId).and("codigo", codigo))
                .firstResultOptional();
    }

    /**
     * Variante con filtro adicional de tipo de insumo (compatible con la
     * sección destino del APU). Usada por la carga de plantillas APU para
     * garantizar que un código MO no se reutilice como EQUIPO, etc.
     */
    public Optional<Insumo> findByBaseYcodigoYTipo(Long baseId, String codigo, TipoInsumo tipo) {
        return find(
                        "baseId = :baseId and codigo = :codigo and tipo = :tipo",
                        Parameters.with("baseId", baseId).and("codigo", codigo).and("tipo", tipo))
                .firstResultOptional();
    }

    public Optional<Insumo> findByIdYBase(Long id, Long baseId) {
        return find("id = :id and baseId = :baseId", Parameters.with("id", id).and("baseId", baseId))
                .firstResultOptional();
    }

    /**
     * Plan 07 — lookup de insumo por {@code publicId} UUIDv7 dentro de una base
     * especificada por su {@code BIGINT} interno. La autorización (owner-to-404)
     * se cierra en la capa superior (resource o {@code BaseInsumosService}).
     */
    public Optional<Insumo> findByPublicIdAndBase(UUID publicId, Long baseId) {
        return find(
                        "publicId = :publicId and baseId = :baseId",
                        Parameters.with("publicId", publicId).and("baseId", baseId))
                .firstResultOptional();
    }

    /**
     * Lo mismo y bloquea la fila ({@code for no key update}): espera a quien lo esté cambiando y lee lo que guardó.
     * No choca con el {@code for key share} de {@link #bloquearCentrales}.
     */
    public Optional<Insumo> bloquearPorPublicIdYBase(UUID publicId, Long baseId) {
        return find("publicId = ?1 and baseId = ?2", publicId, baseId)
                .withLock(LockModeType.PESSIMISTIC_WRITE)
                .firstResultOptional();
    }

    public List<Insumo> listarDeBase(Long baseId) {
        return find("baseId = :baseId order by id", Parameters.with("baseId", baseId))
                .list();
    }

    /**
     * Bloquea estos insumos centrales, y antes sus bases, para copiarlos o enlazarlos. Quien borre uno espera a que
     * termine la copia; si ya lo estaba borrando, se le espera aquí. Cambiar un precio no choca con este bloqueo.
     *
     * @return los que siguen existiendo
     */
    public Set<Long> bloquearCentrales(Collection<Long> centrales) {
        if (centrales.isEmpty()) return Set.of();
        Set<Long> vivos = Set.of();
        for (String sql : List.of(
                "select b.id from base_insumos b where b.id in (select c.base_id from insumo c where c.id = any(:ids)) "
                        + "order by b.id for key share",
                "select c.id from insumo c where c.id = any(:ids) order by c.id for key share")) {
            vivos = new HashSet<>(getEntityManager()
                    .unwrap(Session.class)
                    .createNativeQuery(sql, Long.class)
                    .setParameter("ids", centrales.toArray(Long[]::new))
                    .getResultList());
        }
        return vivos;
    }

    /** Los de una base que se copiaron de ese insumo central, del más antiguo al más nuevo. */
    public List<Insumo> listarPorCentral(Long baseId, Long centralId) {
        return find("baseId = ?1 and insumoCentralId = ?2 order by id", baseId, centralId)
                .list();
    }

    /**
     * Los insumos del proyecto con el central del que se copiaron: {@code [Insumo, Insumo]}. El segundo es nulo si
     * no está enlazado o si la base de ese central está archivada. Es una sola consulta, así que todos los
     * precios son del mismo momento.
     */
    public List<Object[]> listarDeProyectoConSuCentral(Long proyectoId) {
        return getEntityManager()
                .createQuery(
                        "select i, c from Insumo i left join Insumo c on c.id = i.insumoCentralId "
                                + "and c.baseId in (select b.id from BaseInsumos b where not b.archivada) "
                                + "where i.baseId in (select b.id from BaseInsumos b where b.proyectoId = ?1) "
                                + "order by i.id",
                        Object[].class)
                .setParameter(1, proyectoId)
                .getResultList();
    }

    /** De esos insumos centrales, los que la base ya tiene copiados. */
    public Set<Long> centralesCopiados(Long baseId, Collection<Long> centrales) {
        if (centrales.isEmpty()) return Set.of();
        return find("baseId = ?1 and insumoCentralId in ?2", baseId, centrales).stream()
                .map(i -> i.insumoCentralId)
                .collect(Collectors.toSet());
    }

    /** Los insumos de la base propia del proyecto, del más antiguo al más nuevo. */
    public List<Insumo> listarDeProyecto(Long proyectoId) {
        return find(
                        "baseId in (select b.id from BaseInsumos b where b.proyectoId = ?1 and b.tipo = ?2) order by id",
                        proyectoId,
                        TipoBase.PROYECTO)
                .list();
    }

    /**
     * Los insumos de las bases CENTRAL no archivadas y después los de las PERSONAL del usuario, por antigüedad,
     * cuyo código o el original del que deriva ({@code CodigoDerivado.raiz}) está en la lista.
     *
     * @param usuarioId nulo para mirar solo las CENTRAL
     */
    public List<Insumo> listarPorRaizDeCodigo(Collection<String> raices, Long usuarioId) {
        if (raices.isEmpty()) return List.of();
        return getEntityManager()
                .unwrap(Session.class)
                .createNativeQuery(
                        "select i.* from insumo i join base_insumos b on b.id = i.base_id "
                                + "where regexp_replace(i.codigo, ' \\([0-9]+\\)$', '') in (:raices) and not b.archivada "
                                + "and (b.tipo = 'CENTRAL' or b.tipo = 'PERSONAL' and b.usuario_id = :usuario) "
                                + "order by b.tipo <> 'CENTRAL', i.id",
                        Insumo.class)
                .setParameter("raices", raices)
                .setParameter("usuario", usuarioId, Long.class)
                .getResultList();
    }

    public long contarDeBase(Long baseId) {
        return count("baseId = :baseId", Parameters.with("baseId", baseId));
    }

    /** Lleva la descripción del insumo a las filas de APU que lo usan, en todas las versiones. */
    public void copiarDescripcionAFilas(Insumo insumo) {
        copiarAFilas("descripcion", insumo.descripcion, insumo.id);
    }

    public void copiarUnidadAFilas(Insumo insumo) {
        copiarAFilas("unidad", insumo.unidad, insumo.id);
    }

    private void copiarAFilas(String campo, String valor, Long insumoId) {
        getEntityManager()
                .createQuery("update ApuDetalle set " + campo + " = :valor "
                        + "where insumoId = :insumoId and not esHerramientaMenor")
                .setParameter("valor", valor)
                .setParameter("insumoId", insumoId)
                .executeUpdate();
    }

    public long contarUsosEnApuDetalle(Long insumoId) {
        return getEntityManager()
                .createQuery("select count(d) from ApuDetalle d where d.insumoId = :insumoId", Long.class)
                .setParameter("insumoId", insumoId)
                .getSingleResult();
    }

    /** En cuántos APU está, contando los de todas las versiones. */
    public long contarApuQueUsan(Long insumoId) {
        return getEntityManager()
                .createQuery(
                        "select count(distinct s.apuId) from ApuDetalle d, ApuSeccion s "
                                + "where d.insumoId = :insumoId and s.id = d.seccionId",
                        Long.class)
                .setParameter("insumoId", insumoId)
                .getSingleResult();
    }

    /**
     * Plan 032 (P-18) — una fila de APU que referencia el insumo, con el APU al
     * que pertenece y el tipo de su sección. El {@link ApuDetalle} viaja entero
     * porque el override se resuelve con
     * {@code ApuCalculoService.overrideDeDetalle(detalle, tipo)}; duplicar aquí
     * ese {@code switch} sería una segunda tabla capaz de divergir.
     */
    public record UsoEnApu(UUID apuPublicId, String codigo, String descripcion, SeccionTipo tipo, ApuDetalle detalle) {}

    /**
     * Plan 032 (P-18) — filas de APU de <b>este proyecto</b> que referencian el
     * insumo, con su sección (bloque M/N/O/P) y el APU al que pertenecen.
     *
     * <p>El filtro por {@code proyectoId} no es decorativo: {@code apu_detalle}
     * no lleva proyecto encima, y un insumo referenciado desde dos proyectos
     * enseñaría los APUs del otro (RNF-05).</p>
     *
     * <p>{@code ApuDetalle} / {@code ApuSeccion} / {@code Apu} /
     * {@code Presupuesto} sólo declaran columnas {@code Long}, sin asociaciones
     * JPA, así que los joins van por condición explícita. Todo se trae en una
     * sola consulta: un APU puede tener decenas de filas y el N+1 se nota.</p>
     *
     * <p>No se filtra por {@code es_vigente}: el recuento que bloquea el
     * borrado ({@link #contarUsosEnApuDetalle}) tampoco lo hace, y ambas cifras
     * deben coincidir.</p>
     */
    public List<UsoEnApu> listarUsosEnApuDetalle(Long insumoId, Long proyectoId) {
        return getEntityManager()
                .createQuery("""
                        select a.publicId, a.codigo, a.descripcion, s.tipo, d
                        from ApuDetalle d
                        join ApuSeccion s on s.id = d.seccionId
                        join Apu a on a.id = s.apuId
                        join Presupuesto p on p.id = a.presupuestoId
                        where d.insumoId = :insumoId and p.proyectoId = :proyectoId
                        order by a.codigo, s.orden, d.orden
                        """, Object[].class)
                .setParameter("insumoId", insumoId)
                .setParameter("proyectoId", proyectoId)
                .getResultList()
                .stream()
                .map(f ->
                        new UsoEnApu((UUID) f[0], (String) f[1], (String) f[2], (SeccionTipo) f[3], (ApuDetalle) f[4]))
                .toList();
    }

    /** Listado con filtros (tipo, texto, desactualizados) y paginación. */
    public List<Insumo> listarDeBaseConFiltros(
            Long baseId,
            TipoInsumo tipo,
            String q,
            boolean desactualizadosOnly,
            long desactualizadoCorte,
            int pageIndex,
            int pageSize) {
        Filtros f = filtros(baseId, tipo, q, desactualizadosOnly, desactualizadoCorte);
        return find(f.sql + " order by codigo, id", f.params)
                .page(Page.of(pageIndex, pageSize))
                .list();
    }

    public long contarDeBaseConFiltros(
            Long baseId, TipoInsumo tipo, String q, boolean desactualizadosOnly, long desactualizadoCorte) {
        Filtros f = filtros(baseId, tipo, q, desactualizadosOnly, desactualizadoCorte);
        return count(f.sql, f.params);
    }

    public List<Insumo> listarDeBases(List<Long> baseIds, String q, int pageIndex, int pageSize) {
        if (baseIds.isEmpty()) return List.of();
        StringBuilder ql = new StringBuilder("baseId in :baseIds");
        Parameters params = Parameters.with("baseIds", baseIds);
        if (q != null && !q.isBlank()) {
            ql.append(" and (lower(codigo) like :q or lower(str(descripcion)) like :q)");
            params = params.and("q", "%" + q.toLowerCase() + "%");
        }
        ql.append(" order by codigo, id");
        return find(ql.toString(), params).page(Page.of(pageIndex, pageSize)).list();
    }

    /** Insumos de una base cuyo código está en la lista, por código. */
    public Map<String, Insumo> buscarPorCodigos(Long baseId, Collection<String> codigos) {
        if (codigos.isEmpty()) return Map.of();
        return find(
                        "baseId = :baseId and codigo in :codigos",
                        Parameters.with("baseId", baseId).and("codigos", codigos))
                .stream()
                .collect(Collectors.toMap(i -> i.codigo, i -> i));
    }

    public long contarDeBases(List<Long> baseIds, String q) {
        if (baseIds.isEmpty()) return 0L;
        StringBuilder ql = new StringBuilder("baseId in :baseIds");
        Parameters params = Parameters.with("baseIds", baseIds);
        if (q != null && !q.isBlank()) {
            ql.append(" and (lower(codigo) like :q or lower(str(descripcion)) like :q)");
            params = params.and("q", "%" + q.toLowerCase() + "%");
        }
        return count(ql.toString(), params);
    }

    /**
     * WU-03 — Resolución por {@code public_id} (UUIDv7) con scope de owner. Travesía owner:
     * Insumo → BaseInsumos → caller (PERSONAL o dueño del proyecto PROYECTO). Bases CENTRALES
     * quedan fuera de este seam de USUARIO; una fila de otro dueño devuelve
     * {@link Optional#empty()} (mapeo a 404). El {@code public_id} nunca se usa como FK ni
     * como grant de autorización.
     */
    public Optional<Insumo> findByPublicIdAndOwnerScope(UUID publicId, Long callerUsuarioId) {
        return getEntityManager()
                .createQuery(
                        "select i from Insumo i join BaseInsumos b on b.id = i.baseId "
                                + "where i.publicId = :publicId "
                                + "and ((b.tipo = :tipoPersonal and b.usuarioId = :caller) "
                                + "  or (b.tipo = :tipoProyecto and exists "
                                + "      (select 1 from Proyecto p "
                                + "       where p.id = b.proyectoId and p.usuarioId = :caller)))",
                        Insumo.class)
                .setParameter("publicId", publicId)
                .setParameter("caller", callerUsuarioId)
                .setParameter("tipoPersonal", TipoBase.PERSONAL)
                .setParameter("tipoProyecto", TipoBase.PROYECTO)
                .getResultList()
                .stream()
                .findFirst();
    }

    /** Resuelve por UUID público únicamente cuando el insumo pertenece a una base CENTRAL sin archivar. */
    public Optional<Insumo> findCentralActivoByPublicId(UUID publicId) {
        return getEntityManager()
                .createQuery(
                        "select i from Insumo i, BaseInsumos b "
                                + "where i.publicId = :publicId and i.baseId = b.id and b.tipo = :tipoCentral "
                                + "and b.archivada = false",
                        Insumo.class)
                .setParameter("publicId", publicId)
                .setParameter("tipoCentral", TipoBase.CENTRAL)
                .getResultList()
                .stream()
                .findFirst();
    }

    private record Filtros(String sql, Parameters params) {}

    private static Filtros filtros(
            Long baseId, TipoInsumo tipo, String q, boolean desactualizadosOnly, long desactualizadoCorte) {
        StringBuilder ql = new StringBuilder("baseId = :baseId");
        Parameters params = Parameters.with("baseId", baseId);
        if (tipo != null) {
            ql.append(" and tipo = :tipo");
            params = params.and("tipo", tipo);
        }
        if (desactualizadosOnly) {
            ql.append(" and updatedAt < :corte");
            params = params.and("corte", Instant.ofEpochMilli(desactualizadoCorte));
        }
        if (q != null && !q.isBlank()) {
            ql.append(" and (lower(codigo) like :q or lower(str(descripcion)) like :q)");
            params = params.and("q", "%" + q.toLowerCase() + "%");
        }
        return new Filtros(ql.toString(), params);
    }
}
