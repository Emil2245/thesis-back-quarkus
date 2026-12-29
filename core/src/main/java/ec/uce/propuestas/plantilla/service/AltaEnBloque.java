package ec.uce.propuestas.plantilla.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import ec.uce.propuestas.apu.repository.ApuRepository;
import ec.uce.propuestas.insumo.entity.Insumo;
import ec.uce.propuestas.insumo.repository.InsumoRepository;
import ec.uce.propuestas.insumo.service.BaseInsumosService;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.persistence.Query;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.hibernate.Session;

/**
 * Plan 055 — guarda lo que sale de una plantilla con una sentencia por tabla, tenga las filas que tenga. Las
 * filas viajan como un JSON que PostgreSQL abre con {@code jsonb_to_recordset}, y cada una encuentra a su padre
 * por la clave que es única en la versión, como en {@code CopiaDeVersion}: el ítem del capítulo, el código del
 * APU y el tipo de la sección.
 *
 * <p>Los importes entran en cero: quien llama recalcula después.
 */
@ApplicationScoped
public class AltaEnBloque {

    public record CapituloNuevo(String item, String padre, String descripcion, int orden) {}

    public record RubroNuevo(
            String capitulo, String apu, String item, String codigo, String descripcion, String unidad) {}

    private record InsumoNuevo(
            String codigo,
            String tipo,
            String descripcion,
            String unidad,
            BigDecimal precio,
            String fecha,
            Long central) {}

    private record ApuNuevo(String codigo, String descripcion, String unidad, BigDecimal hm) {}

    private record FilaNueva(
            String apu,
            String tipo,
            Long insumo,
            String descripcion,
            Short orden,
            boolean hm,
            BigDecimal cantidad,
            BigDecimal rendimiento,
            String unidad,
            BigDecimal tarifa,
            BigDecimal precio) {}

    @Inject
    ApuRepository apuRepository;

    @Inject
    BaseInsumosService baseInsumosService;

    @Inject
    InsumoRepository insumoRepository;

    @Inject
    ObjectMapper json;

    /** Los insumos que la plantilla trajo de otras bases. Después de esto ya tienen id. */
    void guardarInsumos(InsumosDelProyecto insumos) {
        List<Insumo> nuevos = insumos.sinGuardar();
        if (nuevos.isEmpty()) return;
        // Un administrador pudo borrar alguno mientras tanto: ese entra sin enlace.
        Set<Long> vivos = insumoRepository.bloquearCentrales(nuevos.stream()
                .map(i -> i.insumoCentralId)
                .filter(Objects::nonNull)
                .toList());
        List<InsumoNuevo> filas = new ArrayList<>();
        for (Insumo i : nuevos) {
            if (i.insumoCentralId != null && !vivos.contains(i.insumoCentralId)) i.insumoCentralId = null;
            filas.add(new InsumoNuevo(
                    i.codigo,
                    i.tipo.name(),
                    i.descripcion,
                    i.unidad,
                    i.precioUnitario,
                    i.updatedAt.toString(),
                    i.insumoCentralId));
        }
        Long base = baseInsumosService.asegurarBaseProyecto(insumos.proyecto().id).id;
        Map<String, Insumo> porCodigo = nuevos.stream().collect(Collectors.toMap(i -> i.codigo, Function.identity()));
        for (Object[] guardado : em().createNativeQuery(
                        "insert into insumo (base_id, codigo, tipo, descripcion, unidad, precio_unitario, "
                                + "updated_at, insumo_central_id) "
                                + "select :base, codigo, tipo, descripcion, unidad, precio, fecha, central "
                                + "from jsonb_to_recordset(cast(:filas as jsonb)) as f(n int, codigo text, tipo text, "
                                + "descripcion text, unidad text, precio numeric, fecha timestamptz, central bigint) "
                                + "order by n returning codigo, id",
                        Object[].class)
                .setParameter("base", base)
                .setParameter("filas", escribir(filas))
                .getResultList()) {
            Insumo insumo = porCodigo.get((String) guardado[0]);
            insumo.id = ((Number) guardado[1]).longValue();
            insumo.baseId = base;
        }
    }

    /** Los insumos que faltan y los APU que los usan, con sus cuatro secciones y sus filas. */
    public void guardar(Long presupuestoId, InsumosDelProyecto insumos, List<ApuDePlantilla> apus) {
        guardarInsumos(insumos);
        guardarApus(presupuestoId, apus);
    }

    private void guardarApus(Long presupuestoId, List<ApuDePlantilla> apus) {
        List<ApuNuevo> nuevos = new ArrayList<>();
        List<FilaNueva> filas = new ArrayList<>();
        for (ApuDePlantilla a : apus) {
            nuevos.add(new ApuNuevo(a.codigo(), a.descripcion(), a.unidad(), a.porcentajeHerramientaMenor()));
            for (ApuDePlantilla.Fila f : a.filas()) {
                var d = f.detalle();
                filas.add(new FilaNueva(
                        a.codigo(),
                        f.seccion().name(),
                        f.insumo() == null ? null : f.insumo().id,
                        d.descripcion,
                        d.orden,
                        d.esHerramientaMenor,
                        d.cantidad,
                        d.rendimiento,
                        d.unidad,
                        d.tarifaJornal,
                        d.precioUnitarioTarifa));
            }
        }
        insertar(
                "insert into apu (presupuesto_id, codigo, descripcion, unidad, porcentaje_herramienta_menor) "
                        + "select :presupuesto, codigo, descripcion, unidad, hm from jsonb_to_recordset(cast(:filas as jsonb)) "
                        + "as f(n int, codigo text, descripcion text, unidad text, hm numeric) order by n",
                presupuestoId,
                nuevos);
        insertar(
                "insert into apu_seccion (apu_id, tipo, orden) select a.id, s.tipo, s.orden "
                        + "from jsonb_to_recordset(cast(:filas as jsonb)) as f(n int, codigo text) "
                        + "join apu a on a.presupuesto_id = :presupuesto and a.codigo = f.codigo "
                        + "cross join (values ('EQUIPO', 1), ('MANO_OBRA', 2), ('MATERIAL', 3), ('TRANSPORTE', 4)) "
                        + "s (tipo, orden) order by f.n, s.orden",
                presupuestoId,
                nuevos);
        insertar(
                "insert into apu_detalle (seccion_id, insumo_id, descripcion, orden, es_herramienta_menor, cantidad, "
                        + "rendimiento, unidad, tarifa_jornal, precio_unitario_tarifa) "
                        + "select s.id, f.insumo, f.descripcion, f.orden, f.hm, f.cantidad, f.rendimiento, f.unidad, "
                        + "f.tarifa, f.precio from jsonb_to_recordset(cast(:filas as jsonb)) as f(n int, apu text, "
                        + "tipo text, insumo bigint, descripcion text, orden smallint, hm boolean, cantidad numeric, "
                        + "rendimiento numeric, unidad text, tarifa numeric, precio numeric) "
                        + "join apu a on a.presupuesto_id = :presupuesto and a.codigo = f.apu "
                        + "join apu_seccion s on s.apu_id = a.id and s.tipo = f.tipo order by f.n",
                presupuestoId,
                filas);
    }

    void guardarCapitulos(Long presupuestoId, List<CapituloNuevo> capitulos) {
        insertar(
                "insert into capitulo (presupuesto_id, item, descripcion, orden, total) "
                        + "select :presupuesto, item, descripcion, orden, 0 from jsonb_to_recordset(cast(:filas as jsonb)) "
                        + "as f(n int, item text, descripcion text, orden smallint) order by n",
                presupuestoId,
                capitulos);
        insertar(
                "update capitulo c set parent_id = p.id from jsonb_to_recordset(cast(:filas as jsonb)) "
                        + "as f(item text, padre text) join capitulo p on p.presupuesto_id = :presupuesto "
                        + "and p.item = f.padre where c.presupuesto_id = :presupuesto and c.item = f.item",
                presupuestoId,
                capitulos);
    }

    void guardarRubros(Long presupuestoId, List<RubroNuevo> rubros) {
        insertar(
                "insert into rubro (capitulo_id, apu_id, item, codigo, descripcion, unidad, cantidad, precio_unitario, "
                        + "precio_total) select c.id, a.id, f.item, f.codigo, f.descripcion, f.unidad, 0, 0, 0 "
                        + "from jsonb_to_recordset(cast(:filas as jsonb)) as f(n int, capitulo text, apu text, "
                        + "item text, codigo text, descripcion text, unidad text) "
                        + "join capitulo c on c.presupuesto_id = :presupuesto and c.item = f.capitulo "
                        + "join apu a on a.presupuesto_id = :presupuesto and a.codigo = f.apu order by f.n",
                presupuestoId,
                rubros);
    }

    private void insertar(String sql, Long presupuestoId, List<?> filas) {
        Query q = em().createNativeQuery(sql);
        q.setParameter("presupuesto", presupuestoId);
        q.setParameter("filas", escribir(filas));
        q.executeUpdate();
    }

    /** Las filas numeradas con {@code n}, para guardarlas en su orden. */
    private String escribir(List<?> filas) {
        ArrayNode numeradas = json.createArrayNode();
        for (Object fila : filas) {
            numeradas.add(json.<ObjectNode>valueToTree(fila).put("n", numeradas.size()));
        }
        return numeradas.toString();
    }

    private Session em() {
        return apuRepository.getEntityManager().unwrap(Session.class);
    }
}
