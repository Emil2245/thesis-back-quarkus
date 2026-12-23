package ec.uce.propuestas.recalculo;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import ec.uce.propuestas.apu.entity.Apu;
import ec.uce.propuestas.apu.repository.ApuRepository;
import ec.uce.propuestas.apu.service.ApuCalculoService;
import ec.uce.propuestas.support.ProyectosSembrados;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import jakarta.persistence.EntityManagerFactory;
import java.util.List;
import javax.sql.DataSource;
import org.hibernate.SessionFactory;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Plan 054: el recálculo lee en bloque, escribe solo lo que cambia y da las mismas cifras. */
@QuarkusTest
class RecalculoEnBloqueIT {

    private static final List<String> PROYECTOS =
            List.of(ProyectosSembrados.LICO, ProyectosSembrados.TULCAN, ProyectosSembrados.RECEP);

    /** Casi sin redondear, para que los importes tengan más de los 6 decimales que caben. */
    private static final String SIN_REDONDEAR = "redondeo_costo_hora = NULL, redondeo_costo_fila = NULL, "
            + "redondeo_subtotales = NULL, redondeo_costo_directo = NULL, redondeo_costo_indirecto = NULL, "
            + "redondeo_precio_unitario = 5, redondeo_renglon = NULL, redondeo_empates = 'HALF_EVEN'";

    private static final String TODO_REDONDEADO = "redondeo_costo_hora = 3, redondeo_costo_fila = 5, "
            + "redondeo_subtotales = 4, redondeo_costo_directo = 4, redondeo_costo_indirecto = 3, "
            + "redondeo_precio_unitario = 4, redondeo_renglon = 3, redondeo_empates = 'HALF_UP'";

    @Inject
    DataSource ds;

    @Inject
    EntityManagerFactory fabrica;

    @Inject
    RecalculoService recalculo;

    @Inject
    ApuCalculoService calculo;

    @Inject
    ApuRepository apus;

    ProyectosSembrados base;

    @BeforeEach
    void migrar() {
        base = ProyectosSembrados.migrar(ds);
    }

    @Test
    void repetir_un_recalculo_no_escribe_nada_ni_hace_mas_consultas_con_mas_apu() {
        for (String regla : List.of("redondeo_empates = redondeo_empates", SIN_REDONDEAR, TODO_REDONDEADO)) {
            base.ejecutar("UPDATE parametros_proyecto SET " + regla);
            PROYECTOS.forEach(this::recalcular);

            for (String codigo : PROYECTOS) {
                recalcular(codigo);
                assertEquals(0, estadisticas().getEntityUpdateCount(), codigo + " con " + regla);
            }
            long tulcan = consultas(ProyectosSembrados.TULCAN);
            long recep = consultas(ProyectosSembrados.RECEP);
            assertEquals(tulcan, recep, "298 y 818 APU");
            assertTrue(recep <= 30, "consultas del recálculo: " + recep);
            // LICO tiene dos versiones: el coste es por versión, no por APU.
            assertTrue(consultas(ProyectosSembrados.LICO) <= 2 * recep);
        }
    }

    /** {@code proyectar} lee y calcula cada APU por su cuenta: es el contraste de lo que guarda el bloque. */
    @Test
    void lo_guardado_es_lo_que_da_cada_apu_por_separado_con_cualquier_regla() {
        for (String regla : List.of(SIN_REDONDEAR, TODO_REDONDEADO)) {
            base.ejecutar("UPDATE parametros_proyecto SET porcentaje_herramienta_menor = 0.0433, "
                    + "porcentaje_indirecto = 0.2137, " + regla);
            // Porcentajes propios en un APU de cada proyecto.
            base.ejecutar("UPDATE apu SET porcentaje_indirecto = 0.1111, porcentaje_herramienta_menor = 0.077777 "
                    + "WHERE id IN (SELECT min(id) FROM apu GROUP BY presupuesto_id)");
            for (String codigo : PROYECTOS) {
                recalcular(codigo);
                long version = base.version(codigo, 1).id();
                List<Apu> guardados = QuarkusTransaction.requiringNew()
                        .call(() -> apus.find("presupuestoId", version).list());
                for (Apu apu : guardados) {
                    var uno = QuarkusTransaction.requiringNew().call(() -> calculo.proyectar(apu));
                    assertEquals(
                            List.of(
                                    uno.resumen().cd(),
                                    uno.resumen().ci(),
                                    uno.resumen().ct(),
                                    uno.resumen().pu()),
                            List.of(apu.costoDirecto, apu.costoIndirecto, apu.costoTotal, apu.precioUnitario),
                            codigo + " " + apu.codigo);
                }
                sinFilas(
                        "filas o subtotales que no cuadran",
                        "SELECT a.codigo FROM apu a JOIN apu_seccion s "
                                + "ON s.apu_id = a.id JOIN apu_detalle d ON d.seccion_id = s.id WHERE a.presupuesto_id = "
                                + version + " GROUP BY a.id, s.id HAVING abs(sum(d.costo) - s.subtotal) > 0.0001");
                sinFilas(
                        "rubros con otro precio que su APU",
                        "SELECT r.item FROM rubro r JOIN apu a ON a.id = r.apu_id " + "WHERE a.presupuesto_id = "
                                + version + " AND r.precio_unitario <> a.precio_unitario");
                sinFilas(
                        "el total no es la suma de los rubros",
                        "SELECT p.id::text FROM presupuesto p WHERE p.id = "
                                + version + " AND p.total <> (SELECT sum(r.precio_total) FROM rubro r "
                                + "JOIN capitulo c ON c.id = r.capitulo_id WHERE c.presupuesto_id = p.id)");
            }
        }
    }

    private void sinFilas(String que, String sql) {
        assertEquals(List.of(), base.leer(sql), que);
    }

    private long consultas(String codigo) {
        return ProyectosSembrados.consultas(fabrica, () -> recalcularSinLimpiar(codigo));
    }

    private void recalcular(String codigo) {
        estadisticas().clear();
        recalcularSinLimpiar(codigo);
    }

    private void recalcularSinLimpiar(String codigo) {
        long proyecto = base.version(codigo, 1).proyectoId();
        QuarkusTransaction.requiringNew().run(() -> recalculo.recalcularHmProyecto(proyecto));
    }

    private org.hibernate.stat.Statistics estadisticas() {
        return fabrica.unwrap(SessionFactory.class).getStatistics();
    }
}
