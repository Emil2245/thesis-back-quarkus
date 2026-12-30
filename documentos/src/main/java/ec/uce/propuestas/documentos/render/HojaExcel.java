package ec.uce.propuestas.documentos.render;

import java.math.BigDecimal;
import org.apache.poi.xssf.usermodel.XSSFCell;
import org.openxmlformats.schemas.spreadsheetml.x2006.main.STCellType;

/** Lo que comparten los Excel de APU, presupuesto y cronograma. */
final class HojaExcel {
    private static final int LARGO_NOMBRE = 31;

    private HojaExcel() {}

    /**
     * Nombre de hoja que Excel acepta: sin caracteres reservados ni de control, sin espacios ni comillas
     * simples en los extremos, hasta 31 caracteres y distinto de {@code History}, que Excel se reserva.
     */
    static String nombre(String texto, String porDefecto) {
        String nombre = texto == null ? "" : texto.replaceAll("[\\[\\]:*?/\\\\\\p{Cc}]", " ");
        nombre = cortar(nombre.replaceAll("^[\\s']+", ""), LARGO_NOMBRE).replaceAll("[\\s']+$", "");
        if (nombre.isEmpty()) return porDefecto;
        return nombre.equalsIgnoreCase("History") ? nombre + "_" : nombre;
    }

    /** Los primeros {@code max} caracteres, sin partir un par sustituto. */
    static String cortar(String texto, int max) {
        int fin = Math.min(texto.length(), max);
        if (fin > 0 && Character.isHighSurrogate(texto.charAt(fin - 1))) fin--;
        return texto.substring(0, fin);
    }

    /** Escribe el decimal tal como llega, con su escala; pasar por {@code double} lo cambiaría. */
    static void numero(XSSFCell celda, BigDecimal valor) {
        celda.getCTCell().setT(STCellType.N);
        celda.getCTCell().setV(valor.toPlainString());
    }
}
