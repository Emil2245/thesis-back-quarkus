package ec.uce.propuestas.recalculo;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import ec.uce.propuestas.apu.entity.Apu;
import ec.uce.propuestas.apu.repository.ApuRepository;
import ec.uce.propuestas.apu.service.ApuCalculoService;
import ec.uce.propuestas.support.ProyectosSembrados;
import ec.uce.propuestas.support.ProyectosSembrados.Version;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import jakarta.persistence.EntityManagerFactory;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import javax.sql.DataSource;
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
                var estadisticas = ProyectosSembrados.estadisticas(fabrica);
                recalcular(codigo);
                assertTrue(estadisticas.getEntityLoadCount() > 0, "no se contó nada");
                assertEquals(0, estadisticas.getEntityUpdateCount(), codigo + " con " + regla);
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
            // Otras cantidades: si un costo no se volviera a guardar, se notaría.
            base.ejecutar("UPDATE apu_detalle SET cantidad = cantidad * 1.2345 WHERE NOT es_herramienta_menor");
            PROYECTOS.forEach(this::recalcular);
            for (Version v : List.of(
                    base.version(ProyectosSembrados.LICO, 1),
                    base.version(ProyectosSembrados.LICO, 2),
                    base.version(ProyectosSembrados.TULCAN, 1),
                    base.version(ProyectosSembrados.RECEP, 1))) {
                long version = v.id();
                Set<String> filas = new HashSet<>(base.leer("SELECT concat_ws(' ', d.public_id, d.costo, "
                        + "CASE WHEN s.tipo IN ('EQUIPO', 'MANO_OBRA') AND NOT d.es_herramienta_menor "
                        + "THEN d.costo_hora END) FROM apu_detalle d JOIN apu_seccion s ON s.id = d.seccion_id "
                        + "JOIN apu a ON a.id = s.apu_id WHERE a.presupuesto_id = " + version));
                Set<String> subtotales = new HashSet<>(base.leer("SELECT concat_ws(' ', a.public_id, s.tipo, "
                        + "s.subtotal) FROM apu_seccion s JOIN apu a ON a.id = s.apu_id WHERE a.presupuesto_id = "
                        + version));
                Set<String> filasEsperadas = new HashSet<>();
                Set<String> subtotalesEsperados = new HashSet<>();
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
                            v + " " + apu.codigo);
                    for (var seccion : uno.secciones()) {
                        subtotalesEsperados.add(
                                apu.publicId + " " + seccion.tipo() + " " + escala6(seccion.subtotal()));
                        for (var linea : seccion.lineas()) {
                            boolean conHora = linea.costoHora() != null && !linea.esHerramientaMenor();
                            filasEsperadas.add(linea.detalleId() + " " + escala6(linea.resultado())
                                    + (conHora ? " " + escala6(linea.costoHora()) : ""));
                        }
                    }
                }
                assertEquals(filasEsperadas, filas, "costo y costo hora de " + v);
                assertEquals(subtotalesEsperados, subtotales, "subtotales de " + v);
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

    private static String escala6(BigDecimal valor) {
        return valor.setScale(6, RoundingMode.HALF_UP).toPlainString();
    }

    private void sinFilas(String que, String sql) {
        assertEquals(List.of(), base.leer(sql), que);
    }

    private long consultas(String codigo) {
        return ProyectosSembrados.consultas(fabrica, () -> recalcular(codigo));
    }

    private void recalcular(String codigo) {
        long proyecto = base.version(codigo, 1).proyectoId();
        QuarkusTransaction.requiringNew().run(() -> recalculo.recalcularHmProyecto(proyecto));
    }
}
