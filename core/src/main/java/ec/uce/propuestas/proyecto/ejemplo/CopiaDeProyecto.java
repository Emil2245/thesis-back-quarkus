package ec.uce.propuestas.proyecto.ejemplo;

import ec.uce.propuestas.common.TablaCopiada;
import ec.uce.propuestas.insumo.repository.InsumoRepository;
import ec.uce.propuestas.insumo.service.BaseInsumosService;
import ec.uce.propuestas.insumo.service.CodigoDerivado;
import ec.uce.propuestas.presupuesto.service.CopiaDeVersion;
import ec.uce.propuestas.proyecto.repository.ProyectoRepository;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.hibernate.Session;

/**
 * Plan 055 — copia un proyecto entero a nombre de otro usuario: insumos con sus precios, parámetros, regla de
 * redondeo y todas las versiones ({@link CopiaDeVersion}). Son sentencias {@code INSERT … SELECT}, así que su
 * número depende de cuántas versiones tenga y no de su tamaño. No recalcula: los importes pasan tal cual.
 *
 * <p>No se copian los firmantes, que son personas, ni las exportaciones. Una columna nueva en estas tablas se
 * declara aquí; {@code CopiaDeProyectoIT} falla hasta que se decida.
 *
 * <p>Quien llama tiene bloqueados el proyecto original y sus versiones.
 */
@ApplicationScoped
class CopiaDeProyecto {

    /** Nace en borrador, sin marcar y sin plantilla de origen. El logo va en la fila, así que se copia. */
    static final TablaCopiada PROYECTO = new TablaCopiada(
            "proyecto",
            List.of(
                    "codigo",
                    "descripcion",
                    "anio",
                    "fecha_inicio",
                    "plazo_ejecucion",
                    "plazo_unidad",
                    "direccion_institucional",
                    "subdireccion_institucional",
                    "logo",
                    "titulo_et_1",
                    "titulo_et_2"),
            Map.of("usuario_id", ":usuario", "nombre_proyecto", "coalesce(cast(:nombre as text), o.nombre_proyecto)"),
            Set.of(
                    "id",
                    "public_id",
                    "estado",
                    "disponible_para_copiar",
                    "plantilla_proyecto_origen_id",
                    "created_at",
                    "updated_at"),
            "proyecto o where o.id = :origen");

    /** Un proyecto usa una sola base; si por error tuviera más, sus insumos se tratan como ajenos. */
    private static final String BASE_DEL_ORIGINAL = "(select min(id) from base_insumos where proyecto_id = :origen)";

    static final List<TablaCopiada> TABLAS = List.of(
            new TablaCopiada(
                    "parametros_proyecto",
                    List.of(
                            "porcentaje_herramienta_menor",
                            "porcentaje_indirecto",
                            "iva",
                            "moneda",
                            "mostrar_secciones_vacias",
                            "sufijos_seccion_activos",
                            "mostrar_subtotales_seccion",
                            "mostrar_subtotales_pie",
                            "mostrar_nombre_proyecto_header",
                            "enumerar_apus",
                            "mensaje_footer",
                            "modo_codigo_rubro",
                            "ci_individual_habilitado",
                            "redondeo_costo_hora",
                            "redondeo_costo_fila",
                            "redondeo_subtotales",
                            "redondeo_costo_directo",
                            "redondeo_costo_indirecto",
                            "redondeo_precio_unitario",
                            "redondeo_renglon",
                            "redondeo_empates"),
                    Map.of("proyecto_id", ":nuevo"),
                    Set.of("updated_at"),
                    "parametros_proyecto o where o.proyecto_id = :origen"),
            new TablaCopiada(
                    "base_insumos",
                    List.of("tipo", "archivada"),
                    Map.of(
                            "proyecto_id",
                            ":nuevo",
                            "nombre",
                            "'" + BaseInsumosService.NOMBRE_BASE_PROYECTO + "' || cast(:nuevo as text)"),
                    Set.of("id", "public_id", "usuario_id", "created_at", "updated_at"),
                    "base_insumos o where o.id = " + BASE_DEL_ORIGINAL),
            insumos("o.base_id = " + BASE_DEL_ORIGINAL),
            // El origen de cada versión se pone después, con ORIGENES.
            new TablaCopiada(
                    "presupuesto",
                    List.of("version", "es_vigente", "notas", "porcentaje_indirecto", "total"),
                    Map.of("proyecto_id", ":nuevo", "origen_id", "cast(null as bigint)"),
                    Set.of("id", "public_id", "created_at", "updated_at"),
                    "presupuesto o where o.proyecto_id = :origen"),
            new TablaCopiada(
                    "recalculo_pendiente",
                    List.of(),
                    Map.of("proyecto_id", ":nuevo"),
                    Set.of(),
                    "recalculo_pendiente o where o.proyecto_id = :origen"));

    private static final String INSUMO_AJENO =
            insumos("o.id = :ajeno").asignando("codigo", ":codigo").sql() + " returning id";

    private static final String ORIGENES = "update presupuesto n set origen_id = pn.id "
            + "from presupuesto o join presupuesto po on po.id = o.origen_id "
            + "join presupuesto pn on pn.proyecto_id = :nuevo and pn.version = po.version "
            + "where n.proyecto_id = :nuevo and o.proyecto_id = :origen and o.version = n.version";

    private static final String VERSIONES = "select o.id, n.id from presupuesto o "
            + "join presupuesto n on n.proyecto_id = :nuevo and n.version = o.version "
            + "where o.proyecto_id = :origen order by o.id";

    /** Filas de APU del proyecto. */
    private static final String FILAS = "apu_detalle d join apu_seccion s on s.id = d.seccion_id "
            + "join apu a on a.id = s.apu_id join presupuesto p on p.id = a.presupuesto_id and p.proyecto_id = :nuevo";

    /**
     * updated_at dice de cuándo es el precio, y copiarlo no lo revisa. El enlace con el insumo central se conserva
     * para reconocerlo si se corrige su texto; no trae ningún cambio (plan 060).
     */
    private static TablaCopiada insumos(String cuales) {
        return new TablaCopiada(
                "insumo",
                List.of(
                        "codigo",
                        "tipo",
                        "descripcion",
                        "unidad",
                        "precio_unitario",
                        "updated_at",
                        "insumo_central_id"),
                Map.of("base_id", "bn.id"),
                Set.of("id", "public_id", "created_at"),
                "insumo o join base_insumos bn on bn.proyecto_id = :nuevo where " + cuales);
    }

    @Inject
    ProyectoRepository proyectoRepository;

    @Inject
    InsumoRepository insumoRepository;

    @Inject
    BaseInsumosService baseInsumosService;

    @Inject
    CopiaDeVersion copiaDeVersion;

    /**
     * @param nombre nombre de la copia; {@code null} para dejar el del original
     * @return id interno del proyecto nuevo
     */
    Long copiar(Long origen, Long usuarioId, String nombre) {
        Session em = proyectoRepository.getEntityManager().unwrap(Session.class);
        Long nuevo = em.createNativeQuery(PROYECTO.sql() + " returning id", Long.class)
                .setParameter("origen", origen)
                .setParameter("usuario", usuarioId)
                .setParameter("nombre", nombre)
                .getSingleResult();
        for (TablaCopiada tabla : TABLAS) tabla.copiar(em, origen, nuevo);
        TablaCopiada.ejecutar(em, ORIGENES, origen, nuevo);
        for (Object[] version : em.createNativeQuery(VERSIONES, Object[].class)
                .setParameter("origen", origen)
                .setParameter("nuevo", nuevo)
                .getResultList()) {
            copiaDeVersion.copiarEnOtroProyecto(((Number) version[0]).longValue(), ((Number) version[1]).longValue());
        }
        traerInsumosAjenos(em, nuevo);
        return nuevo;
    }

    /**
     * Un proyecto antiguo puede usar insumos de la base personal de su dueño. En la copia se vuelven insumos
     * propios, con el mismo precio y su fecha, para que nadie más la pueda cambiar.
     */
    private void traerInsumosAjenos(Session em, Long nuevo) {
        List<Object[]> ajenos = em.createNativeQuery(
                        "select distinct i.id, i.codigo from " + FILAS + " join insumo i on i.id = d.insumo_id "
                                + "join base_insumos b on b.id = i.base_id "
                                + "where b.proyecto_id is distinct from :nuevo order by i.id",
                        Object[].class)
                .setParameter("nuevo", nuevo)
                .getResultList();
        if (ajenos.isEmpty()) return;
        Long base = baseInsumosService.asegurarBaseProyecto(nuevo).id;
        for (Object[] ajeno : ajenos) {
            Long copia = em.createNativeQuery(INSUMO_AJENO, Long.class)
                    .setParameter("nuevo", nuevo)
                    .setParameter("ajeno", ajeno[0])
                    .setParameter("codigo", codigoLibre(base, (String) ajeno[1]))
                    .getSingleResult();
            em.createNativeQuery("update apu_detalle set insumo_id = :copia where insumo_id = :ajeno and id in "
                            + "(select d.id from " + FILAS + ")")
                    .setParameter("copia", copia)
                    .setParameter("ajeno", ajeno[0])
                    .setParameter("nuevo", nuevo)
                    .executeUpdate();
        }
    }

    private String codigoLibre(Long base, String codigo) {
        String libre = codigo;
        for (int n = 2; insumoRepository.findByBaseYcodigo(base, libre).isPresent(); n++) {
            libre = CodigoDerivado.derivar(codigo, n);
        }
        return libre;
    }
}
