package ec.uce.propuestas.documentos.render;

import java.util.regex.Pattern;

/**
 * El presupuesto lleva siempre una nota de que los precios no incluyen IVA y el mensaje de pie de un proyecto
 * nuevo dice lo mismo. Aquí se decide cuál de los dos se imprime, para que salga una sola vez.
 */
final class NotaIva {
    static final String TEXTO = "Nota: los precios no incluyen IVA";

    private static final String NO_INCLUYE = "no\\s+incluyen?\\s+(el\\s+)?(IVA\\b|I\\.V\\.A\\.?)";
    private static final int OPCIONES = Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE;
    private static final Pattern LO_DICE = Pattern.compile("\\bprecios?\\b[^.\\n]*\\b" + NO_INCLUYE, OPCIONES);
    private static final Pattern SOLO_LO_DICE = Pattern.compile(
            "\\s*(nota:\\s*)?((los|estos|este|el)\\s+)?precios?\\s+" + NO_INCLUYE + "\\s*\\.?\\s*", OPCIONES);

    private NotaIva() {}

    /** Falta la nota si el mensaje del proyecto ya lo dice junto con otra cosa. */
    static boolean hayQuePonerla(String mensaje) {
        return mensaje == null
                || esSoloLaNota(mensaje)
                || !LO_DICE.matcher(mensaje).find();
    }

    /** El mensaje no añade nada a la nota. */
    static boolean esSoloLaNota(String mensaje) {
        return SOLO_LO_DICE.matcher(mensaje).matches();
    }
}
