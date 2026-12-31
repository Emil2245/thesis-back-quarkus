package ec.uce.propuestas.documentos.render;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * El APU dice al pie que el precio no incluye IVA, el presupuesto lo dice junto al precio total y el mensaje de
 * un proyecto nuevo lo repite. Aquí se decide qué se imprime para que salga una sola vez.
 */
final class NotaIva {
    /** Como la escribe el formulario del APU. */
    static final String TEXTO = "ESTE PRECIO NO INCLUYE IVA.";

    private static final String IVA =
            "(el\\s+)?(impuesto\\s+al\\s+valor\\s+agregado(\\s*\\(IVA\\))?|IVA\\b|I\\.V\\.A\\.?)";
    private static final String NO_INCLUYE = "(no\\s+incluyen?|sin)\\s+" + IVA;
    /** El precio de la obra o del rubro; «el precio del transporte» es otra cosa y no cuenta. */
    private static final String PRECIO = "\\b(precios?|valor(es)?)(\\s+(unitarios?|total(es)?|ofertados?|indicados?"
            + "|referencial(es)?|de\\s+(la|esta)\\s+(oferta|propuesta|obra)|del\\s+(rubro|presupuesto|proyecto)))*\\s+";

    private static final int OPCIONES = Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE;
    private static final Pattern LO_DICE = Pattern.compile(PRECIO + NO_INCLUYE, OPCIONES);
    private static final Pattern SOLO_LO_DICE = Pattern.compile(
            "\\s*(nota:\\s*)?((los|estos|este|el)\\s+)?(" + PRECIO + ")?" + NO_INCLUYE + "\\s*\\.?\\s*", OPCIONES);

    private NotaIva() {}

    /** Pie del APU: la nota, salvo que el mensaje ya lo diga junto con otra cosa, y el mensaje si añade algo. */
    static List<String> conNota(String mensaje) {
        var lineas = new ArrayList<String>();
        if (!tieneAlgoMas(mensaje) || !LO_DICE.matcher(mensaje).find()) lineas.add(TEXTO);
        if (tieneAlgoMas(mensaje)) lineas.add(mensaje);
        return lineas;
    }

    /** El mensaje dice algo aparte de que el precio no incluye IVA. */
    static boolean tieneAlgoMas(String mensaje) {
        return mensaje != null
                && !mensaje.isBlank()
                && !SOLO_LO_DICE.matcher(mensaje).matches();
    }
}
