package ec.uce.propuestas.cronograma.service;

import ec.uce.propuestas.cronograma.entity.Actividad;
import ec.uce.propuestas.cronograma.mapper.CronogramaMapper;
import java.math.BigDecimal;
import java.util.Map;
import java.util.function.UnaryOperator;

/**
 * Único sitio que cambia el avance de una actividad ya creada (plan 051).
 *
 * <p>El avance es siempre el reparto de partida llevado al peso actual. Escalar el resultado del
 * recálculo anterior acumularía los restos del redondeo, y volver a los mismos parámetros daría otros
 * importes por mes. El reparto de partida es el que había la última vez que alguien lo fijó; se guarda
 * en el primer cambio de peso y vacío significa que es el avance actual.</p>
 */
final class RepartoAvance {

    private RepartoAvance() {}

    /** El recálculo cambió el peso: escala desde el reparto de partida y lo conserva. */
    static void cambiarPeso(Actividad a, BigDecimal pesoNuevo) {
        if (a.avancePartida == null) {
            a.avancePartida = a.avancePorPeriodo;
            a.pesoPartida = a.pesoPonderado;
        }
        a.pesoPonderado = pesoNuevo;
        escalar(a);
    }

    /** Alguien fijó el reparto: el nuevo avance pasa a ser el de partida. */
    static void fijar(Actividad a, Map<String, String> avance) {
        if (avance.equals(CronogramaMapper.leerMapa(a.avancePorPeriodo))) return;
        a.avancePorPeriodo = CronogramaMapper.escribirMapa(avance);
        a.avancePartida = null;
        a.pesoPartida = null;
    }

    /**
     * Alguien movió, redimensionó o quitó períodos. Con peso cero el avance es todo ceros y no dice cómo
     * estaba repartido, así que el cambio se aplica al reparto de partida.
     */
    static void transformar(Actividad a, UnaryOperator<Map<String, String>> cambio) {
        if (a.pesoPonderado.signum() == 0 && a.pesoPartida != null && a.pesoPartida.signum() != 0) {
            a.avancePartida = CronogramaMapper.escribirMapa(cambio.apply(CronogramaMapper.leerMapa(a.avancePartida)));
            escalar(a);
        } else {
            fijar(a, cambio.apply(CronogramaMapper.leerMapa(a.avancePorPeriodo)));
        }
    }

    private static void escalar(Actividad a) {
        a.avancePorPeriodo = CronogramaMapper.escribirMapa(AvancePatchCalculos.reescalar(
                CronogramaMapper.leerMapa(a.avancePartida), a.pesoPartida, a.pesoPonderado));
    }
}
