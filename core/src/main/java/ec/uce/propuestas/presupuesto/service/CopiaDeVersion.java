package ec.uce.propuestas.presupuesto.service;

import ec.uce.propuestas.presupuesto.repository.PresupuestoRepository;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Plan 054 — copia el contenido de una versión en otra ya creada y vacía, con un {@code INSERT … SELECT} por
 * tabla: el número de sentencias no depende del tamaño del presupuesto.
 *
 * <p>Cada fila nueva encuentra a su padre por la clave que es única dentro de la versión: el {@code item} del
 * capítulo, el {@code codigo} del APU y el {@code tipo} de la sección. Un APU tiene un solo rubro y un rubro,
 * una sola actividad. El código del rubro no sirve de clave porque puede repetirse. Los insumos no se copian:
 * son del proyecto.
 *
 * <p>Todas las columnas de las tablas copiadas están declaradas aquí. Si una migración añade una,
 * {@code CopiaDeVersionIT} falla hasta que se decida si se copia.
 *
 * <p>Quien llama tiene bloqueados el proyecto y la versión de origen, así que nadie la cambia a medias.
 */
@ApplicationScoped
class CopiaDeVersion {

    /**
     * @param copiadas columnas que pasan tal cual
     * @param asignadas columnas que cambian en la copia, con su expresión SQL
     * @param sinCopiar columnas que se quedan con el valor por defecto de la base
     * @param desde de dónde salen las filas; {@code o} es la fila que se copia
     */
    record Tabla(
            String nombre, List<String> copiadas, Map<String, String> asignadas, Set<String> sinCopiar, String desde) {

        /** El orden por id conserva el desempate de quienes ordenan por él. */
        String sql() {
            String columnas = Stream.concat(asignadas.keySet().stream(), copiadas.stream())
                    .collect(Collectors.joining(", "));
            String valores = Stream.concat(
                            asignadas.values().stream(), copiadas.stream().map(c -> "o." + c))
                    .collect(Collectors.joining(", "));
            return "insert into " + nombre + " (" + columnas + ") select " + valores + " from " + desde
                    + " order by o.id";
        }
    }

    /** En orden: cada tabla necesita que las anteriores ya estén copiadas. */
    static final List<Tabla> TABLAS = List.of(
            // El padre se pone al final, con PADRES.
            new Tabla(
                    "capitulo",
                    List.of("item", "descripcion", "orden", "total"),
                    Map.of("presupuesto_id", ":nuevo", "parent_id", "cast(null as bigint)"),
                    Set.of("id", "public_id"),
                    "capitulo o where o.presupuesto_id = :origen"),
            // porcentaje_descuento está en desuso desde el plan 015.
            new Tabla(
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
            new Tabla(
                    "apu_seccion",
                    List.of("tipo", "subtotal", "orden"),
                    Map.of("apu_id", "an.id"),
                    Set.of("id"),
                    "apu_seccion o join apu ao on ao.id = o.apu_id "
                            + "join apu an on an.presupuesto_id = :nuevo and an.codigo = ao.codigo "
                            + "where ao.presupuesto_id = :origen"),
            new Tabla(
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
                    Map.of("seccion_id", "sn.id"),
                    Set.of("id", "public_id"),
                    "apu_detalle o join apu_seccion so on so.id = o.seccion_id join apu ao on ao.id = so.apu_id "
                            + "join apu an on an.presupuesto_id = :nuevo and an.codigo = ao.codigo "
                            + "join apu_seccion sn on sn.apu_id = an.id and sn.tipo = so.tipo "
                            + "where ao.presupuesto_id = :origen"),
            new Tabla(
                    "rubro",
                    List.of("item", "codigo", "descripcion", "unidad", "cantidad", "precio_unitario", "precio_total"),
                    Map.of("capitulo_id", "cn.id", "apu_id", "an.id"),
                    Set.of("id", "public_id"),
                    "rubro o join capitulo co on co.id = o.capitulo_id join apu ao on ao.id = o.apu_id "
                            + "join capitulo cn on cn.presupuesto_id = :nuevo and cn.item = co.item "
                            + "join apu an on an.presupuesto_id = :nuevo and an.codigo = ao.codigo "
                            + "where co.presupuesto_id = :origen"),
            new Tabla(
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
            new Tabla(
                    "actividad",
                    List.of("peso_ponderado", "avance_por_periodo", "avance_partida", "peso_partida"),
                    Map.of("cronograma_id", "cn.id", "rubro_id", "rn.id"),
                    Set.of("id", "public_id"),
                    "actividad o join cronograma co on co.id = o.cronograma_id join rubro ro on ro.id = o.rubro_id "
                            + "join apu ao on ao.id = ro.apu_id "
                            + "join cronograma cn on cn.presupuesto_id = :nuevo "
                            + "join apu an on an.presupuesto_id = :nuevo and an.codigo = ao.codigo "
                            + "join rubro rn on rn.apu_id = an.id "
                            + "where co.presupuesto_id = :origen"));

    private static final String PADRES = "update capitulo n set parent_id = pn.id "
            + "from capitulo o join capitulo po on po.id = o.parent_id "
            + "join capitulo pn on pn.presupuesto_id = :nuevo and pn.item = po.item "
            + "where n.presupuesto_id = :nuevo and o.presupuesto_id = :origen and o.item = n.item";

    @Inject
    PresupuestoRepository presupuestoRepository;

    void copiar(Long origenId, Long nuevoId) {
        for (Tabla tabla : TABLAS) ejecutar(tabla.sql(), origenId, nuevoId);
        ejecutar(PADRES, origenId, nuevoId);
    }

    private void ejecutar(String sql, Long origenId, Long nuevoId) {
        presupuestoRepository
                .getEntityManager()
                .createNativeQuery(sql)
                .setParameter("origen", origenId)
                .setParameter("nuevo", nuevoId)
                .executeUpdate();
    }
}
