package ec.uce.propuestas.plantilla.service;

import ec.uce.propuestas.apu.entity.ApuDetalle;
import ec.uce.propuestas.insumo.entity.Insumo;
import ec.uce.propuestas.motor.SeccionTipo;
import java.math.BigDecimal;
import java.util.List;

/** Un APU que sale de una plantilla y todavía no se ha guardado. */
public record ApuDePlantilla(
        String codigo, String descripcion, String unidad, BigDecimal porcentajeHerramientaMenor, List<Fila> filas) {

    /**
     * @param detalle la fila, sin su sección ni su insumo
     * @param insumo el insumo del proyecto, quizá también sin guardar; nulo si la fila queda pendiente
     */
    public record Fila(SeccionTipo seccion, ApuDetalle detalle, Insumo insumo) {}
}
