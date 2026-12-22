package ec.uce.propuestas.apu.service;

import static org.junit.jupiter.api.Assertions.assertEquals;

import ec.uce.propuestas.apu.entity.ApuDetalle;
import ec.uce.propuestas.apu.entity.ApuSeccion;
import ec.uce.propuestas.motor.SeccionTipo;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** H-2.4 — sin fila de herramienta menor, cada fila de equipo conserva su propio costo. */
class FilasSinHerramientaMenorTest {

    private static final List<ApuSeccion> SECCIONES =
            List.of(seccion(1, SeccionTipo.EQUIPO), seccion(2, SeccionTipo.MANO_OBRA));

    @Test
    void sin_hm_el_equipo_ocupa_los_primeros_lugares() {
        assertEquals(
                Map.of(10L, 0, 11L, 1, 20L, 2),
                ApuCalculoService.mapearDetallesACalc(
                        List.of(fila(10, 1, false), fila(11, 1, false), fila(20, 2, false)), SECCIONES));
    }

    @Test
    void con_hm_el_primer_lugar_es_suyo_aunque_no_este_primera() {
        assertEquals(
                Map.of(10L, 1, 11L, 0, 20L, 2),
                ApuCalculoService.mapearDetallesACalc(
                        List.of(fila(10, 1, false), fila(11, 1, true), fila(20, 2, false)), SECCIONES));
    }

    private static ApuSeccion seccion(long id, SeccionTipo tipo) {
        ApuSeccion s = new ApuSeccion();
        s.id = id;
        s.tipo = tipo;
        return s;
    }

    private static ApuDetalle fila(long id, long seccionId, boolean hm) {
        ApuDetalle d = new ApuDetalle();
        d.id = id;
        d.seccionId = seccionId;
        d.esHerramientaMenor = hm;
        return d;
    }
}
