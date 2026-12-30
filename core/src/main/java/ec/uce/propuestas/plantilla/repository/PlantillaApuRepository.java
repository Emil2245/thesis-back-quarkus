package ec.uce.propuestas.plantilla.repository;

import ec.uce.propuestas.plantilla.entity.PlantillaApu;
import io.quarkus.hibernate.orm.panache.PanacheRepositoryBase;
import io.quarkus.panache.common.Page;
import io.quarkus.panache.common.Parameters;
import jakarta.enterprise.context.ApplicationScoped;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.hibernate.Session;

@ApplicationScoped
public class PlantillaApuRepository implements PanacheRepositoryBase<PlantillaApu, Long> {

    /**
     * WU-03 — Resolución por {@code public_id} (UUIDv7) con scope de owner. Reglas de
     * visibilidad:
     * <ul>
     *   <li>{@code SISTEMA} → visible para todos los usuarios autenticados (no lleva owner)</li>
     *   <li>{@code PERSONAL} → caller == {@code usuarioId}</li>
     * </ul>
     * Una fila ajena devuelve {@link Optional#empty()} (mapeo a 404).
     */
    public Optional<PlantillaApu> findByPublicIdAndOwnerScope(UUID publicId, Long callerUsuarioId) {
        return getEntityManager()
                .createQuery(
                        "select pl from PlantillaApu pl "
                                + "where pl.publicId = :publicId "
                                + "and (pl.tipo = :tipoSistema or "
                                + "     (pl.tipo = :tipoPersonal and pl.usuarioId = :caller))",
                        PlantillaApu.class)
                .setParameter("publicId", publicId)
                .setParameter("caller", callerUsuarioId)
                .setParameter("tipoSistema", PlantillaApu.Tipo.SISTEMA)
                .setParameter("tipoPersonal", PlantillaApu.Tipo.PERSONAL)
                .getResultList()
                .stream()
                .findFirst();
    }

    /** Las de la lista que el caller puede ver, con la misma regla que {@link #findByPublicIdAndOwnerScope}. */
    public List<PlantillaApu> listarVisibles(Collection<UUID> publicIds, Long callerUsuarioId) {
        return find(
                        "publicId in ?1 and (tipo = ?2 or tipo = ?3 and usuarioId = ?4)",
                        publicIds,
                        PlantillaApu.Tipo.SISTEMA,
                        PlantillaApu.Tipo.PERSONAL,
                        callerUsuarioId)
                .list();
    }

    /** Una línea de plantilla que puede ser de un insumo. Sin el identificador, lo nombra solo por su texto. */
    public record LineaDeInsumo(Long plantillaId, boolean nombraAlCentral, String descripcion, String unidad) {}

    /**
     * Las líneas de una sección que nombran este insumo por su identificador o, si no traen ninguno, por su código o
     * uno derivado ({@code CodigoDerivado}). En este caso falta comparar el texto.
     *
     * @param usuarioId dueño de las plantillas; nulo para mirar todas
     */
    public List<LineaDeInsumo> lineasQueNombran(UUID insumoPublicId, String seccion, String raiz, Long usuarioId) {
        return getEntityManager()
                .unwrap(Session.class)
                .createNativeQuery(
                        "select p.id, l->>'insumoCentralId' is not null, l->>'insumoDescripcion', l->>'insumoUnidad' "
                                + "from plantilla_apu p cross join lateral jsonb_path_query(p.snapshot_secciones, "
                                + "'$.secciones[*] ? (@.tipo == $tipo).lineas[*]', jsonb_build_object('tipo', cast(:tipo as text))) l "
                                + "where (l->>'insumoCentralId' = :insumo or l->>'insumoCentralId' is null "
                                + "and regexp_replace(l->>'insumoCodigo', ' \\([0-9]+\\)$', '') = :raiz) "
                                + "and (cast(:usuario as bigint) is null or p.usuario_id = cast(:usuario as bigint))",
                        Object[].class)
                .setParameter("tipo", seccion)
                .setParameter("insumo", insumoPublicId.toString())
                .setParameter("raiz", raiz)
                .setParameter("usuario", usuarioId, Long.class)
                .getResultList()
                .stream()
                .map(f -> new LineaDeInsumo(((Number) f[0]).longValue(), (Boolean) f[1], (String) f[2], (String) f[3]))
                .toList();
    }

    /** Plan 036 — lookup administrativo restringido a plantillas SISTEMA. */
    public Optional<PlantillaApu> findSistemaByPublicId(UUID publicId) {
        return find("publicId = ?1 and tipo = ?2", publicId, PlantillaApu.Tipo.SISTEMA)
                .firstResultOptional();
    }

    /**
     * Plan 04 (P-26) — Listado de plantillas por tipo, orden estable por nombre.
     */
    public List<PlantillaApu> listarPorTipo(PlantillaApu.Tipo tipo) {
        return find("tipo = :tipo order by nombre", Parameters.with("tipo", tipo))
                .list();
    }

    /** Plan 036 — listado administrativo paginado y estable de plantillas SISTEMA. */
    public List<PlantillaApu> listarSistemaAdmin(String q, int page, int size) {
        if (q != null && !q.isBlank()) {
            String filtro = "%" + escaparLike(q.toLowerCase()) + "%";
            return find(
                            "tipo = ?1 and (lower(nombre) like ?2 escape '!' or "
                                    + "lower(coalesce(descripcionRubro, '')) like ?2 escape '!') order by nombre, id",
                            PlantillaApu.Tipo.SISTEMA,
                            filtro)
                    .page(Page.of(page, size))
                    .list();
        }
        return find("tipo = ?1 order by nombre, id", PlantillaApu.Tipo.SISTEMA)
                .page(Page.of(page, size))
                .list();
    }

    public long contarSistemaAdmin(String q) {
        if (q != null && !q.isBlank()) {
            String filtro = "%" + escaparLike(q.toLowerCase()) + "%";
            return count(
                    "tipo = ?1 and (lower(nombre) like ?2 escape '!' or "
                            + "lower(coalesce(descripcionRubro, '')) like ?2 escape '!')",
                    PlantillaApu.Tipo.SISTEMA,
                    filtro);
        }
        return count("tipo", PlantillaApu.Tipo.SISTEMA);
    }

    private static String escaparLike(String value) {
        return value.replace("!", "!!").replace("%", "!%").replace("_", "!_");
    }

    /** Qué se compara en una búsqueda (plan 062). En los dos vale el comienzo de cada palabra. */
    public enum Comparacion {
        /** Por la raíz: «excavaciones» y «excav» encuentran «excavación». */
        RAICES("p.busqueda_fts", "websearch_to_tsquery('public.spanish_unaccent', :q)"),
        /** Tal como está escrito: «eléctri» y «contra», que el diccionario cambia o descarta. No usa el índice. */
        LITERAL(
                "to_tsvector('simple', public.unaccent(concat_ws(' ', p.nombre, p.descripcion_rubro)))",
                "websearch_to_tsquery('simple', public.unaccent(:q))");

        private final String desde;
        private final String condicion;
        private final String orden;

        /**
         * {@code b.exacta} es la búsqueda tal cual y {@code b.comienzos}, la misma con {@code :*} en cada palabra,
         * menos en las que se excluyen con un guion: primero se añade a todas y luego se quita a esas.
         */
        Comparacion(String documento, String consulta) {
            String palabra = "''([^'']|'''')+''";
            desde = " cross join (select e exacta, cast(regexp_replace(regexp_replace(cast(e as text), '" + palabra
                    + "', '\\&:*', 'g'), '(!" + palabra + "):[*]', '\\1', 'g') as tsquery) comienzos from (select "
                    + consulta + " e) c offset 0) b ";
            condicion = " and (" + documento + " @@ b.exacta or " + documento + " @@ b.comienzos) ";
            // Las exactas van delante, en su orden: un comienzo nunca las saca de la primera página.
            // ts_rank_cd ordena casi igual, pero con 40 palabras repetidas tarda cien veces más.
            orden = documento + " @@ b.exacta desc, ts_rank(" + documento + ", case when " + documento
                    + " @@ b.exacta then b.exacta else b.comienzos end) desc, ";
        }
    }

    /** Si alguna de las que el caller puede ver se llama exactamente así. */
    public boolean hayConNombre(String nombre, Long callerUsuarioId) {
        return count(
                        "nombre = ?1 and (tipo = ?2 or usuarioId = ?3)",
                        nombre,
                        PlantillaApu.Tipo.SISTEMA,
                        callerUsuarioId)
                > 0;
    }

    /** Plan 001 — paginated PostgreSQL FTS search with owner scope. */
    public List<PlantillaApu> buscar(
            Long callerUsuarioId,
            List<PlantillaApu.Tipo> tipos,
            String q,
            Comparacion comparacion,
            int page,
            int size) {
        boolean fts = q != null && !q.isBlank();
        String sql = "select p.* from plantilla_apu p" + (fts ? comparacion.desde : " ")
                + "where p.tipo in (:tipos) and (p.tipo = 'SISTEMA' "
                + "or (p.tipo = 'PERSONAL' and p.usuario_id = :caller)) " + (fts ? comparacion.condicion : "")
                + "order by " + (fts ? comparacion.orden : "")
                + "case p.tipo when 'SISTEMA' then 0 else 1 end, p.nombre, p.public_id";
        var query = getEntityManager()
                .createNativeQuery(sql, PlantillaApu.class)
                .setParameter("tipos", tipos.stream().map(Enum::name).toList())
                .setParameter("caller", callerUsuarioId)
                .setFirstResult(page * size)
                .setMaxResults(size);
        if (fts) query.setParameter("q", q.trim());
        @SuppressWarnings("unchecked")
        List<PlantillaApu> result = query.getResultList();
        return result;
    }

    /** Plan 001 — count using exactly the same owner/type/FTS filters. */
    public long contarBusqueda(Long callerUsuarioId, List<PlantillaApu.Tipo> tipos, String q, Comparacion comparacion) {
        boolean fts = q != null && !q.isBlank();
        String sql = "select count(*) from plantilla_apu p" + (fts ? comparacion.desde : " ")
                + "where p.tipo in (:tipos) and (p.tipo = 'SISTEMA' "
                + "or (p.tipo = 'PERSONAL' and p.usuario_id = :caller)) " + (fts ? comparacion.condicion : "");
        var query = getEntityManager()
                .createNativeQuery(sql)
                .setParameter("tipos", tipos.stream().map(Enum::name).toList())
                .setParameter("caller", callerUsuarioId);
        if (fts) query.setParameter("q", q.trim());
        return ((Number) query.getSingleResult()).longValue();
    }

    /**
     * Plan 04 (P-26) — Listado de plantillas PERSONAL del caller, orden estable
     * por nombre.
     */
    public List<PlantillaApu> listarPorTipoYDuenno(PlantillaApu.Tipo tipo, Long usuarioId) {
        return find(
                        "tipo = :tipo and usuarioId = :uid order by nombre",
                        Parameters.with("tipo", tipo).and("uid", usuarioId))
                .list();
    }
}
