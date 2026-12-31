package ec.uce.propuestas.presupuesto.service;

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
import java.util.List;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Plan 054: el desglose lee todos los APU de una vez, sin cambiar ninguna cifra. */
@QuarkusTest
class LecturasEnBloqueIT {

    @Inject
    DataSource ds;

    @Inject
    EntityManagerFactory fabrica;

    @Inject
    ResumenComponentesService resumen;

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
    void el_desglose_hace_las_mismas_consultas_con_11_y_con_818_apu() {
        long pequeno = consultasDelDesglose(base.version(ProyectosSembrados.LICO, 1));
        long grande = consultasDelDesglose(base.version(ProyectosSembrados.RECEP, 1));

        assertEquals(pequeno, grande);
        assertTrue(grande <= 12, "consultas del desglose: " + grande);
    }

    /** {@code proyectar} lee cada APU por su cuenta: sirve de contraste para el cálculo en bloque. */
    @Test
    void calcular_en_bloque_da_lo_mismo_que_apu_por_apu() {
        for (String codigo : List.of(ProyectosSembrados.LICO, ProyectosSembrados.TULCAN, ProyectosSembrados.RECEP)) {
            long version = base.version(codigo, 1).id();
            List<Apu> todos = QuarkusTransaction.requiringNew()
                    .call(() -> apus.find("presupuestoId", version).list());
            var enBloque = QuarkusTransaction.requiringNew().call(() -> calculo.calcularTodos(todos));

            assertEquals(todos.size(), enBloque.size());
            for (Apu apu : todos) {
                var uno = QuarkusTransaction.requiringNew().call(() -> calculo.proyectar(apu));
                var c = enBloque.get(apu.id);
                String donde = codigo + " " + apu.codigo;
                assertEquals(
                        List.of(
                                uno.resumen().cd(),
                                uno.resumen().ci(),
                                uno.resumen().ct(),
                                uno.resumen().pu()),
                        escala6(c.costoDirecto(), c.costoIndirecto(), c.costoTotal(), c.precioUnitario()),
                        donde);
                assertEquals(
                        uno.secciones().stream().map(s -> s.subtotal()).toList(),
                        escala6(c.subtotalM(), c.subtotalN(), c.subtotalO(), c.subtotalP()),
                        donde);
            }
        }
    }

    private long consultasDelDesglose(Version v) {
        return ProyectosSembrados.consultas(fabrica, () -> resumen.obtenerResumen(v.publicId(), v.usuarioId()));
    }

    private static List<BigDecimal> escala6(BigDecimal... valores) {
        return List.of(valores).stream()
                .map(v -> v.setScale(6, RoundingMode.HALF_UP))
                .toList();
    }
}
