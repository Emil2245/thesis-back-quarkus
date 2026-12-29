package ec.uce.propuestas.plantilla.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import ec.uce.propuestas.plantilla.dto.PlantillaApuCrearRequest;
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

/** Plan 055: aplicar plantillas hace las mismas consultas con 298 y con 818 APU. */
@QuarkusTest
class PlantillasEnBloqueIT {

    @Inject
    DataSource ds;

    @Inject
    EntityManagerFactory fabrica;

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
