package ec.uce.propuestas.documentos.render;

import ec.uce.propuestas.documentos.contract.DocumentProjectionV1.ApuRow;
import ec.uce.propuestas.documentos.contract.DocumentProjectionV1.SeccionTipo;
import java.util.List;

/** Rótulos del análisis de precios unitarios del formulario oficial (tabla 1.6), iguales en Excel y en PDF. */
final class FormularioApu {
    static final String TITULO = "ANÁLISIS DE PRECIOS UNITARIOS";
    static final String RUBRO = "Rubro: ";
    static final String UNIDAD = "Unidad: ";
    /** Va en blanco, como en los publicados: el APU no guarda otro detalle que su descripción, que es el rubro. */
    static final String DETALLE = "Detalle:";

    static final String CODIGO = "Código: ";
    static final String COSTO_DIRECTO = "TOTAL COSTO DIRECTO (M+N+O+P)";
    /** El porcentaje del proyecto ya incluye la utilidad, así que va en una sola fila. */
    static final String INDIRECTOS = "INDIRECTOS Y UTILIDAD %";

    static final String COSTO_TOTAL = "COSTO TOTAL DEL RUBRO";
    static final String VALOR_OFERTADO = "VALOR OFERTADO";

    private static final List<String> LETRAS_POR_HORA = List.of("", "A", "B", "C=A*B", "R", "D=C*R");
    private static final List<String> LETRAS = List.of("", "", "A", "B", "C=A*B");

    private FormularioApu() {}

    static boolean porHora(SeccionTipo tipo) {
        return tipo == SeccionTipo.EQUIPO || tipo == SeccionTipo.MANO_OBRA;
    }

    static List<String> columnas(SeccionTipo tipo) {
        return switch (tipo) {
            case EQUIPO -> List.of("Descripción", "Cantidad", "Tarifa", "Costo hora", "Rendimiento", "Costo");
            case MANO_OBRA -> List.of("Descripción", "Cantidad", "Jornal/hr", "Costo hora", "Rendimiento", "Costo");
            case MATERIAL -> List.of("Descripción", "Unidad", "Cantidad", "Precio unitario", "Costo");
            case TRANSPORTE -> List.of("Descripción", "Unidad", "Cantidad", "Tarifa", "Costo");
        };
    }

    /** Cómo sale cada columna de las anteriores. */
    static List<String> letras(SeccionTipo tipo) {
        return porHora(tipo) ? LETRAS_POR_HORA : LETRAS;
    }

    /** Primera columna con números; las de antes llevan texto. */
    static int primeraNumerica(SeccionTipo tipo) {
        return porHora(tipo) ? 1 : 2;
    }

    static String subtotal(SeccionTipo tipo) {
        return "SUBTOTAL "
                + switch (tipo) {
                    case EQUIPO -> "M";
                    case MANO_OBRA -> "N";
                    case MATERIAL -> "O";
                    case TRANSPORTE -> "P";
                };
    }

    /** La herramienta menor lleva su porcentaje en la descripción. */
    static String descripcion(ApuRow fila, int decimales) {
        return fila.porcentajeHerramientaMenor() == null
                ? fila.descripcion()
                : "Herramienta Menor " + NumeroImpreso.porcentaje(fila.porcentajeHerramientaMenor(), decimales) + " MO";
    }

    /**
     * La herramienta menor es un porcentaje de la mano de obra: no tiene costo hora y se guarda con 0. Impreso,
     * ese 0 contradiría D=C*R, así que la casilla se ve vacía.
     */
    static boolean sinCostoHora(ApuRow fila) {
        return (fila.porcentajeHerramientaMenor() != null || fila.detalle().herramientaMenor())
                && fila.costoHora() != null
                && fila.costoHora().signum() == 0;
    }
}
