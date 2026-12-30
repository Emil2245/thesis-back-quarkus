package ec.uce.propuestas.documentos.render;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import org.apache.poi.ss.usermodel.BorderStyle;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.xssf.usermodel.XSSFCell;
import org.apache.poi.xssf.usermodel.XSSFSheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.openxmlformats.schemas.spreadsheetml.x2006.main.STCellType;

/** Lo que comparten los Excel de APU, presupuesto y cronograma. */
final class HojaExcel {
    private static final int LARGO_NOMBRE = 31;
    /** Excel no admite filas más altas. */
    private static final float ALTO_MAXIMO = 409;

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

    static void numerarPaginas(XSSFSheet hoja) {
        hoja.getFooter().setCenter("Página &P de &N");
    }

    static void bordes(CellStyle estilo) {
        estilo.setBorderTop(BorderStyle.THIN);
        estilo.setBorderBottom(BorderStyle.THIN);
        estilo.setBorderLeft(BorderStyle.THIN);
        estilo.setBorderRight(BorderStyle.THIN);
    }

    /**
     * Alto en puntos para que {@code texto} se lea entero en {@code ancho} caracteres con ajuste de texto.
     * Excel no calcula el alto de las celdas combinadas, así que lo fija quien escribe la fila.
     */
    static float alto(String texto, int ancho) {
        return Math.min(ALTO_MAXIMO, 15 * lineas(texto, ancho) + 3);
    }

    /**
     * El texto entero si cabe en una fila de altura cómoda; si no, en trozos de diez renglones de 30 caracteres,
     * cortados entre palabras. El primero va con los datos de la fila y los demás, en filas de continuación.
     */
    static List<String> fragmentos(String text) {
        int renglones = 0;
        for (String line : text.split("\n", -1)) renglones += Math.max(1, (line.length() + 29) / 30);
        if (text.length() <= 32767 && renglones <= 16) return List.of(text);
        var result = new ArrayList<String>();
        int start = 0;
        while (start < text.length()) {
            int end = start;
            int lines = 1;
            int columns = 0;
            int boundary = start;
            while (end < text.length()) {
                int cp = text.codePointAt(end);
                int nextLines = lines;
                int nextColumns = columns + (cp == '\t' ? 4 : 1);
                if (cp == '\n') {
                    nextLines++;
                    nextColumns = 0;
                } else if (nextColumns > 30) {
                    nextLines++;
                    nextColumns = 1;
                }
                if (nextLines > 10) break;
                end += Character.charCount(cp);
                lines = nextLines;
                columns = nextColumns;
                if (Character.isWhitespace(cp)) boundary = end;
            }
            if (end < text.length() && boundary > start) end = boundary;
            result.add(text.substring(start, end));
            start = end;
        }
        return result.isEmpty() ? List.of("") : List.copyOf(result);
    }

    /** El texto se lee entero en una sola fila: no llega al alto máximo de Excel. */
    static boolean cabe(String texto, int ancho) {
        return texto.length() <= 32767 && alto(texto, ancho) < ALTO_MAXIMO;
    }

    /** Renglones que ocupa el texto partido por palabras; una mayúscula ocupa más que una cifra. */
    static int lineas(String texto, int ancho) {
        int disponible = Math.max(1, ancho - 1) * 10;
        int lineas = 0;
        for (String parrafo : texto.split("\n", -1)) {
            lineas++;
            int usado = 0;
            for (String palabra : parrafo.split("(?<=\\s)")) {
                int largo = palabra.codePoints().map(HojaExcel::decimas).sum();
                if (usado > 0 && usado + largo > disponible) {
                    lineas++;
                    usado = 0;
                }
                usado += largo;
                // Una palabra más larga que la columna se parte.
                lineas += (usado - 1) / disponible;
                usado = usado == 0 ? 0 : (usado - 1) % disponible + 1;
            }
        }
        return lineas;
    }

    /** Ancho aproximado de un carácter, en décimas del ancho de una cifra. */
    private static int decimas(int caracter) {
        if (caracter >= 0x1100) return 22;
        if (Character.isWhitespace(caracter)) return caracter == '\t' ? 40 : 6;
        if ("MWmw@%".indexOf(caracter) >= 0) return 16;
        if ("fijlrtI.,:;'()".indexOf(caracter) >= 0) return 6;
        return Character.isUpperCase(caracter) ? 12 : 10;
    }

    /** Escribe el decimal tal como llega, con su escala; pasar por {@code double} lo cambiaría. */
    static void numero(XSSFCell celda, BigDecimal valor) {
        celda.getCTCell().setT(STCellType.N);
        celda.getCTCell().setV(valor.toPlainString());
    }

    /**
     * Con un formato de decimales opcionales ({@code 0.###}), Excel escribe «1.» en un entero. Esas celdas pasan
     * a un formato sin punto; hay como mucho un estilo más por cada estilo de ese tipo, no uno por celda.
     */
    static void quitarPuntoSuelto(XSSFWorkbook libro) {
        var enteros = new HashMap<Short, CellStyle>();
        for (var hoja : libro)
            for (var fila : hoja)
                for (var celda : fila) {
                    if (celda.getCellType() != CellType.NUMERIC) continue;
                    var estilo = celda.getCellStyle();
                    String formato = estilo.getDataFormatString();
                    if (!formato.contains("0.#") || !esEntero(((XSSFCell) celda).getRawValue())) continue;
                    celda.setCellStyle(enteros.computeIfAbsent(estilo.getIndex(), indice -> {
                        var entero = libro.createCellStyle();
                        entero.cloneStyleFrom(estilo);
                        entero.setDataFormat(libro.createDataFormat().getFormat(formato.replaceAll("0\\.#+", "0")));
                        return entero;
                    }));
                }
    }

    private static boolean esEntero(String valor) {
        return new BigDecimal(valor).stripTrailingZeros().scale() <= 0;
    }
}
