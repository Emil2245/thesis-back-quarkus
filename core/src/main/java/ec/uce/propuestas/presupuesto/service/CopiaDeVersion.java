package ec.uce.propuestas.presupuesto.service;

import ec.uce.propuestas.common.TablaCopiada;
import ec.uce.propuestas.presupuesto.repository.PresupuestoRepository;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Plan 054 — copia el contenido de una versión en otra ya creada y vacía, con un {@code INSERT … SELECT} por
 * tabla: el número de sentencias no depende del tamaño del presupuesto.
 *
 * <p>Cada fila nueva encuentra a su padre por la clave que es única dentro de la versión: el {@code item} del
 * capítulo, el {@code codigo} del APU y el {@code tipo} de la sección. Un APU tiene un solo rubro y un rubro,
 * una sola actividad. El código del rubro no sirve de clave porque puede repetirse. Los insumos no se copian
 * aquí: son del proyecto.
 *
 * <p>Todas las columnas de las tablas copiadas están declaradas aquí. Si una migración añade una,
 * {@code CopiaDeVersionIT} falla hasta que se decida si se copia.
 *
 * <p>Quien llama tiene bloqueados el proyecto y la versión de origen, así que nadie la cambia a medias.
 */
@ApplicationScoped
public class CopiaDeVersion {

    private static final String APU_NUEVO =
            nuevo("an.codigo, an.id", "apu an where an.presupuesto_id = :nuevo", "ao.codigo");

    /**
     * El id de la fila nueva que tiene esa clave. Los de la versión nueva se leen una sola vez, a un mapa. Con un
     * {@code join}, PostgreSQL no sabe todavía cuántas filas tiene esa versión, supone que una y, con 818 APU,
     * unas veces cruzaba todas con todas y otras no: de 0,8 a 2,8 s (plan 061). Si falta una clave la copia
     * falla, en vez de perder la fila.
     */
    private static String nuevo(String claveEId, String desde, String clave) {
        return "cast((select jsonb_object_agg(" + claveEId + ") from " + desde + ") ->> " + clave + " as bigint)";
    }

    /** En orden: cada tabla necesita que las anteriores ya estén copiadas. */
    static final List<TablaCopiada> TABLAS = List.of(
            // El padre se pone al final, con PADRES.
            new TablaCopiada(
                    "capitulo",
                    List.of("item", "descripcion", "orden", "total"),
                    Map.of("presupuesto_id", ":nuevo", "parent_id", "cast(null as bigint)"),
                    Set.of("id", "public_id"),
                    "capitulo o where o.presupuesto_id = :origen"),
            // porcentaje_descuento está en desuso desde el plan 015.
            new TablaCopiada(
                    "apu",
                    List.of(
                            "codigo",
                            "descripcion",
                            "unidad",
                            "porcentaje_indirecto",
                            "porcentaje_herramienta_menor",
                            "especificacion_tecnica",
                            "costo_directo",
                            "costo_indirecto",
                            "costo_total",
                            "precio_unitario"),
                    Map.of("presupuesto_id", ":nuevo"),
                    Set.of("id", "public_id", "created_at", "updated_at", "porcentaje_descuento"),
                    "apu o where o.presupuesto_id = :origen"),
            new TablaCopiada(
                    "apu_seccion",
                    List.of("tipo", "subtotal", "orden"),
                    Map.of("apu_id", APU_NUEVO),
                    Set.of("id"),
                    "apu_seccion o join apu ao on ao.id = o.apu_id where ao.presupuesto_id = :origen"),
            new TablaCopiada(
                    "apu_detalle",
                    List.of(
                            "insumo_id",
                            "descripcion",
                            "orden",
                            "es_herramienta_menor",
                            "cantidad",
                            "tarifa_jornal",
                            "costo_hora",
                            "rendimiento",
                            "unidad",
                            "precio_unitario_tarifa",
                            "costo"),
                    Map.of(
                            "seccion_id",
                            nuevo(
                                    "an.codigo || ' ' || sn.tipo, sn.id",
                                    "apu an join apu_seccion sn on sn.apu_id = an.id where an.presupuesto_id = :nuevo",
                                    "(ao.codigo || ' ' || so.tipo)")),
                    Set.of("id", "public_id"),
                    "apu_detalle o join apu_seccion so on so.id = o.seccion_id join apu ao on ao.id = so.apu_id "
                            + "where ao.presupuesto_id = :origen"),
            new TablaCopiada(
                    "rubro",
                    List.of("item", "codigo", "descripcion", "unidad", "cantidad", "precio_unitario", "precio_total"),
                    Map.of(
                            "capitulo_id",
                            nuevo("cn.item, cn.id", "capitulo cn where cn.presupuesto_id = :nuevo", "co.item"),
                            "apu_id",
                            APU_NUEVO),
                    Set.of("id", "public_id"),
                    "rubro o join capitulo co on co.id = o.capitulo_id join apu ao on ao.id = o.apu_id "
                            + "where co.presupuesto_id = :origen"),
            new TablaCopiada(
                    "cronograma",
                    List.of(
                            "unidad_tiempo",
                            "numero_periodos",
                            "total_general_revisado",
                            "fecha_revision",
                            "presupuesto_fingerprint_revisado"),
                    Map.of("presupuesto_id", ":nuevo"),
                    Set.of("id", "public_id", "updated_at"),
                    "cronograma o where o.presupuesto_id = :origen"),
            new TablaCopiada(
                    "actividad",
                    List.of("peso_ponderado", "avance_por_periodo", "avance_partida", "peso_partida"),
                    Map.of(
                            "cronograma_id",
                            "(select cn.id from cronograma cn where cn.presupuesto_id = :nuevo)",
                            "rubro_id",
                            nuevo(
                                    "an.codigo, rn.id",
                                    "apu an join rubro rn on rn.apu_id = an.id where an.presupuesto_id = :nuevo",
                                    "ao.codigo")),
                    Set.of("id", "public_id"),
                    "actividad o join cronograma co on co.id = o.cronograma_id join rubro ro on ro.id = o.rubro_id "
                            + "join apu ao on ao.id = ro.apu_id "
                            + "where co.presupuesto_id = :origen"));

    private static final String PADRES = "update capitulo n set parent_id = pn.id "
            + "from capitulo o join capitulo po on po.id = o.parent_id "
            + "join capitulo pn on pn.presupuesto_id = :nuevo and pn.item = po.item "
            + "where n.presupuesto_id = :nuevo and o.presupuesto_id = :origen and o.item = n.item";

    /**
     * El insumo con el mismo código en la base del proyecto nuevo. Uno que no sea de la base del original (la
     * primera, si por error tuviera más) se queda como está; quien llama decide qué hacer con él.
     */
    private static final String INSUMO_DEL_OTRO_PROYECTO = "coalesce("
            + nuevo("n.codigo, n.id", "insumo n where n.base_id = " + baseDe(":nuevo"), codigoSiEsDe(":origen"))
            + ", o.insumo_id)";

    private static String baseDe(String version) {
        return "(select min(b.id) from base_insumos b join presupuesto p on p.proyecto_id = b.proyecto_id where p.id = "
                + version + ")";
    }

    private static String codigoSiEsDe(String version) {
        return "(select i.codigo from insumo i where i.id = o.insumo_id and i.base_id = " + baseDe(version) + ")";
    }

    private static final List<TablaCopiada> EN_OTRO_PROYECTO = TABLAS.stream()
            .map(t -> t.nombre().equals("apu_detalle") ? t.asignando("insumo_id", INSUMO_DEL_OTRO_PROYECTO) : t)
            .toList();

    /** Plan 061: los mismos capítulos, rubros y APU, sin cantidades de obra ni cronograma. */
    private static final List<TablaCopiada> ESTRUCTURA = EN_OTRO_PROYECTO.stream()
            .filter(t -> !Set.of("cronograma", "actividad").contains(t.nombre()))
            .map(t -> switch (t.nombre()) {
                case "capitulo" -> t.asignando("total", "0");
                case "rubro" -> t.asignando("cantidad", "0").asignando("precio_total", "0");
                default -> t;
            })
            .toList();

    @Inject
    PresupuestoRepository presupuestoRepository;

    /** Copia dentro del mismo proyecto: las filas siguen usando los mismos insumos. */
    void copiar(Long origenId, Long nuevoId) {
        copiar(TABLAS, origenId, nuevoId);
    }

    /** Copia en un proyecto que ya tiene copiados los insumos del original, con sus mismos códigos. */
    public void copiarEnOtroProyecto(Long origenId, Long nuevoId) {
        copiar(EN_OTRO_PROYECTO, origenId, nuevoId);
    }

    /** Como {@link #copiarEnOtroProyecto}, con las cantidades y los totales en cero y sin cronograma. */
    public void copiarEstructuraEnOtroProyecto(Long origenId, Long nuevoId) {
        copiar(ESTRUCTURA, origenId, nuevoId);
    }

    private void copiar(List<TablaCopiada> tablas, Long origenId, Long nuevoId) {
        EntityManager em = presupuestoRepository.getEntityManager();
        for (TablaCopiada tabla : tablas) tabla.copiar(em, origenId, nuevoId);
        TablaCopiada.ejecutar(em, PADRES, origenId, nuevoId);
    }
}
