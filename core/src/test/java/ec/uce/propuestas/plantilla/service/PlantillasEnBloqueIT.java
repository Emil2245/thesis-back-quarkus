package ec.uce.propuestas.plantilla.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import ec.uce.propuestas.plantilla.dto.PlantillaApuCrearRequest;
import ec.uce.propuestas.plantilla.dto.ProyectoDesdePlantillaResponse;
import ec.uce.propuestas.presupuesto.dto.PlantillaLoteRequest;
import ec.uce.propuestas.presupuesto.dto.PlantillaLoteResponse;
import ec.uce.propuestas.presupuesto.service.PlantillaLoteService;
import ec.uce.propuestas.support.ProyectosSembrados;
import ec.uce.propuestas.support.ProyectosSembrados.Version;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import jakarta.persistence.EntityManagerFactory;
import java.util.List;
import java.util.UUID;
import javax.sql.DataSource;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Plan 055: guardar y aplicar plantillas hace las mismas consultas con 298 y con 818 APU. */
@QuarkusTest
class PlantillasEnBloqueIT {

    @Inject
    DataSource ds;

    @Inject
    EntityManagerFactory fabrica;

    @Inject
    PlantillaProyectoService deProyecto;

    @Inject
    PlantillaApuService deApu;

    @Inject
    PlantillaLoteService lotes;

    ProyectosSembrados base;
    Version tulcan;
    Version recep;

    @BeforeEach
    void migrar() {
        base = ProyectosSembrados.migrar(ds);
        base.ejecutar("UPDATE proyecto SET usuario_id = (SELECT id FROM usuario WHERE email = '"
                + ProyectosSembrados.ADMIN + "') WHERE codigo = '" + ProyectosSembrados.TULCAN + "'");
        tulcan = base.version(ProyectosSembrados.TULCAN, 1);
        recep = base.version(ProyectosSembrados.RECEP, 1);
    }

    @Test
    void una_plantilla_de_proyecto_no_hace_mas_consultas_con_mas_apu() {
        assertEquals(
                ProyectosSembrados.consultas(fabrica, () -> guardar(tulcan)),
                ProyectosSembrados.consultas(fabrica, () -> guardar(recep)),
                "guardar");
        // Las dos encuentran insumos que copiar; sin ninguno se ahorrarían las consultas que los guardan.
        ponerEnElCatalogo(tulcan);
        ponerEnElCatalogo(recep);
        UUID deTulcan = guardar(tulcan);
        UUID deRecep = guardar(recep);
        assertEquals(consultas(() -> aplicar(deTulcan)), consultas(() -> aplicar(deRecep)), "aplicar");
    }

    /** Con todos los insumos en el catálogo del usuario, cada APU cuesta lo mismo que en el original. */
    @Test
    void una_plantilla_de_818_apu_reproduce_filas_y_costos_con_los_precios_del_catalogo() {
        ponerEnElCatalogo(recep);
        UUID plantilla = guardar(recep);

        ProyectoDesdePlantillaResponse nuevo = aplicar(plantilla);

        assertEquals(List.of(), nuevo.advertencias());
        long version =
                Long.parseLong(base.leer("SELECT p.id FROM presupuesto p JOIN proyecto y ON y.id = p.proyecto_id "
                                + "WHERE y.public_id = '" + nuevo.proyecto().id() + "'")
                        .getFirst());
        for (String sql : List.of(
                // Costos de cada APU y su lugar en el presupuesto.
                "SELECT concat_ws('|', c.item, padre.item, c.descripcion, c.orden, r.item, r.codigo, r.descripcion, "
                        + "r.unidad, r.precio_unitario, a.codigo, a.descripcion, a.unidad, "
                        + "a.porcentaje_herramienta_menor, a.costo_directo, a.costo_indirecto, a.costo_total, "
                        + "a.precio_unitario) FROM capitulo c LEFT JOIN capitulo padre ON padre.id = c.parent_id "
                        + "LEFT JOIN rubro r ON r.capitulo_id = c.id LEFT JOIN apu a ON a.id = r.apu_id "
                        + "WHERE c.presupuesto_id = :v ORDER BY c.id, r.id",
                "SELECT concat_ws('|', a.codigo, s.tipo, s.orden, s.subtotal, d.orden, i.codigo, i.precio_unitario, "
                        + "to_jsonb(d) - '{id,public_id,seccion_id,insumo_id,descripcion,unidad}'::text[]) FROM apu a "
                        + "JOIN apu_seccion s ON s.apu_id = a.id LEFT JOIN apu_detalle d ON d.seccion_id = s.id "
                        + "LEFT JOIN insumo i ON i.id = d.insumo_id WHERE a.presupuesto_id = :v "
                        + "ORDER BY a.id, s.orden, d.orden")) {
            List<String> original = base.leer(sql.replace(":v", Long.toString(recep.id())));
            assertTrue(original.size() >= 818, "" + original.size());
            assertEquals(original, base.leer(sql.replace(":v", Long.toString(version))));
        }
        // El texto es el de su insumo central, ya corregido, y no el del ejemplo (plan 062).
        assertEquals(
                List.of("true|0"),
                base.leer(
                        "SELECT concat_ws('|', (count(*) > 0)::text, count(*) FILTER (WHERE (d.descripcion, d.unidad) "
                                + "IS DISTINCT FROM (c.descripcion, c.unidad))) FROM apu a JOIN apu_seccion s ON s.apu_id = a.id "
                                + "JOIN apu_detalle d ON d.seccion_id = s.id JOIN insumo i ON i.id = d.insumo_id "
                                + "JOIN insumo c ON c.id = i.insumo_central_id WHERE a.presupuesto_id = " + version));
        assertEquals(
                List.of("611"),
                base.leer("SELECT count(*) FROM insumo i JOIN base_insumos b ON b.id = i.base_id JOIN proyecto y "
                        + "ON y.id = b.proyecto_id WHERE y.public_id = '"
                        + nuevo.proyecto().id() + "'"));
    }

    /** El mismo lote en un presupuesto de 298 APU y en otro de 818, con plantillas de pocas y de muchas filas. */
    @Test
    void un_lote_de_plantillas_de_apu_no_depende_de_las_filas_ni_del_presupuesto() {
        List<UUID> cortas = plantillas("ASC");
        List<UUID> largas = plantillas("DESC");
        // Entra primero una vez en cada uno: después los insumos ya están.
        for (Version v : List.of(tulcan, recep)) {
            aplicarLote(v, cortas);
            aplicarLote(v, largas);
        }
        String enTulcan = consultas(() -> aplicarLote(tulcan, largas));
        assertEquals(enTulcan, consultas(() -> aplicarLote(recep, largas)));
        assertEquals(enTulcan, consultas(() -> aplicarLote(recep, cortas)));

        PlantillaLoteResponse r = aplicarLote(recep, largas);
        assertEquals(20, r.resultados().size());
        assertEquals("APU-899", r.resultados().get(0).codigo());
        assertEquals(largas, r.resultados().stream().map(x -> x.plantillaId()).toList());
        // Cada copia cuesta lo mismo que su APU original y su rubro vale el precio de una unidad.
        assertEquals(
                List.of(),
                base.leer(
                        "SELECT n.codigo FROM apu n JOIN plantilla_apu t ON t.nombre = n.descripcion AND t.tipo = 'PERSONAL' "
                                + "JOIN apu o ON o.presupuesto_id = n.presupuesto_id AND o.codigo = split_part(t.nombre, ' ', 2) "
                                + "LEFT JOIN rubro r ON r.apu_id = n.id WHERE n.presupuesto_id = " + recep.id()
                                + " AND (n.costo_total <> o.costo_total OR r.precio_total IS DISTINCT FROM n.precio_unitario)"));
    }

    /** Copia los insumos del proyecto a una base personal de su dueño. */
    private void ponerEnElCatalogo(Version v) {
        base.ejecutar("INSERT INTO base_insumos (nombre, tipo, usuario_id) VALUES ('Mis precios', 'PERSONAL', "
                + v.usuarioId() + ")");
        base.ejecutar("INSERT INTO insumo (base_id, codigo, tipo, descripcion, unidad, precio_unitario) "
                + "SELECT (SELECT max(id) FROM base_insumos), i.codigo, i.tipo, i.descripcion, i.unidad, i.precio_unitario "
                + "FROM insumo i JOIN base_insumos b ON b.id = i.base_id WHERE b.proyecto_id = " + v.proyectoId()
                + " ORDER BY i.id");
    }

    /** 20 plantillas con las APU de RE-CEP que menos o más filas tienen. */
    private List<UUID> plantillas(String orden) {
        return base
                .leer("SELECT a.id FROM apu a JOIN apu_seccion s ON s.apu_id = a.id JOIN apu_detalle d "
                        + "ON d.seccion_id = s.id WHERE a.presupuesto_id = " + recep.id()
                        + " AND a.codigo NOT LIKE 'APU-%' GROUP BY a.id ORDER BY count(*) " + orden + ", a.id LIMIT 20")
                .stream()
                .map(id -> {
                    String codigo =
                            base.leer("SELECT codigo FROM apu WHERE id = " + id).getFirst();
                    return deApu.guardarDesdeApu(
                                    Long.parseLong(id),
                                    new PlantillaApuCrearRequest("Copia " + codigo, null),
                                    recep.usuarioId())
                            .id();
                })
                .toList();
    }

    private PlantillaLoteResponse aplicarLote(Version v, List<UUID> plantillas) {
        // Con el capítulo dicho: buscar el último cuesta una consulta por nivel.
        String capitulo = base.leer("SELECT public_id FROM capitulo WHERE parent_id IS NULL AND presupuesto_id = "
                        + v.id() + " ORDER BY id")
                .getFirst();
        return lotes.aplicar(
                v.publicId(), new PlantillaLoteRequest(UUID.fromString(capitulo), plantillas), v.usuarioId());
    }

    private UUID guardar(Version v) {
        return deProyecto
                .guardarDesdeProyecto(v.proyecto(), "Plantilla", null, v.usuarioId())
                .id();
    }

    private ProyectoDesdePlantillaResponse aplicar(UUID plantilla) {
        return deProyecto.aplicar(plantilla, "Desde plantilla", recep.usuarioId());
    }

    /**
     * Lo que no puede crecer con los APU: las consultas y las altas de una en una. Los importes que escribe el
     * recálculo sí crecen; van en lotes y aquí solo se comprueba que no haya nada más.
     */
    private String consultas(Runnable accion) {
        long sentencias = ProyectosSembrados.consultas(fabrica, accion);
        Statistics s = fabrica.unwrap(SessionFactory.class).getStatistics();
        assertTrue(s.getQueryExecutionCount() <= 40, "consultas: " + s.getQueryExecutionCount());
        assertTrue(sentencias <= s.getEntityUpdateCount() + 80, "sentencias: " + sentencias);
        return s.getQueryExecutionCount() + " consultas y " + s.getEntityInsertCount() + " altas";
    }
}
