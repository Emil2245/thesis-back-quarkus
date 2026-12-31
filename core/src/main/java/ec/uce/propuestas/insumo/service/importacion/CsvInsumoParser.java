package ec.uce.propuestas.insumo.service.importacion;

import ec.uce.propuestas.insumo.entity.TipoInsumo;
import java.io.IOException;
import java.io.StringReader;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.apache.commons.csv.CSVRecord;

/**
 * Parser de CSV de insumos (P-15) — MODO PURO, sin I/O ni framework.
 * La cabecera se lee por nombre y en cualquier orden. Requeridas: codigo,
 * descripcion, precio. Opcionales: tipo (MATERIAL por defecto) y unidad
 * (requerida salvo MANO_OBRA/EQUIPO, que son siempre 'h').
 * Valida fila a fila (RNF-09).
 *
 * <p>Las columnas se separan con coma o, como guarda Excel en español, con punto y coma; en ese caso el
 * precio puede llevar coma decimal.
 */
public final class CsvInsumoParser {

    private static final CSVFormat FORMAT =
            CSVFormat.DEFAULT.builder().setIgnoreEmptyLines(true).setTrim(true).build();

    /** Un precio como 1.234, que en un archivo con punto y coma puede ser mil doscientos o uno con decimales. */
    private static final Pattern MILES = Pattern.compile("[+-]?[1-9]\\d{0,2}(\\.\\d{3})+");

    private static final int CODIGO_MAX = 50;
    private static final int UNIDAD_MAX = 10;
    private static final int PRECIO_ENTEROS_MAX = 8;
    private static final int PRECIO_DECIMALES = 6;

    private CsvInsumoParser() {}

    /**
     * @param csv contenido del archivo (UTF-8).
     * @throws IllegalArgumentException si el archivo es ilegible o le faltan columnas.
     */
    public static List<FilaInsumo> parse(byte[] csv) {
        if (csv == null || csv.length == 0) {
            throw new IllegalArgumentException("El archivo está vacío");
        }
        String contenido;
        try {
            contenido = StandardCharsets.UTF_8
                    .newDecoder()
                    .decode(ByteBuffer.wrap(csv))
                    .toString();
        } catch (CharacterCodingException e) {
            throw new IllegalArgumentException("El archivo no está en UTF-8: guárdelo como «CSV UTF-8»");
        }
        // La marca que Excel pone al principio: delante de una comilla rompería la primera columna.
        if (contenido.startsWith("\uFEFF")) contenido = contenido.substring(1);
        char separador = separador(contenido);
        List<FilaInsumo> filas = new ArrayList<>();
        Set<String> vistos = new HashSet<>();
        try (CSVParser parser = FORMAT.builder().setDelimiter(separador).build().parse(new StringReader(contenido))) {
            Map<String, Integer> cols = null;
            for (CSVRecord r : parser) {
                if (cols == null) {
                    cols = leerCabecera(r);
                    continue;
                }
                filas.add(validarFila(
                        celda(r, cols, "codigo"),
                        celda(r, cols, "tipo"),
                        celda(r, cols, "descripcion"),
                        celda(r, cols, "unidad"),
                        celda(r, cols, "precio"),
                        separador == ';',
                        vistos));
            }
        } catch (IOException | UncheckedIOException | IllegalStateException e) {
            throw new IllegalArgumentException("El archivo no es un CSV válido: revise las comillas sin cerrar");
        }
        if (filas.isEmpty()) {
            throw new IllegalArgumentException("El archivo no contiene filas de datos");
        }
        return filas;
    }

    /** El que más se repite en la cabecera, sin contar lo que va entre comillas. */
    private static char separador(String csv) {
        String cabecera =
                csv.lines().filter(l -> !l.isBlank()).findFirst().orElse("").replaceAll("\"[^\"]*\"", "");
        long comas = cabecera.chars().filter(c -> c == ',').count();
        long puntosYComa = cabecera.chars().filter(c -> c == ';').count();
        return puntosYComa > comas ? ';' : ',';
    }

    private static Map<String, Integer> leerCabecera(CSVRecord r) {
        Map<String, Integer> cols = new HashMap<>();
        for (int i = 0; i < r.size(); i++) {
            String nombre = r.get(i).trim().toLowerCase(Locale.ROOT);
            if (nombre.equals("preciounitario") || nombre.equals("precio_unitario")) {
                nombre = "precio";
            }
            cols.putIfAbsent(nombre, i);
        }
        for (String req : List.of("codigo", "descripcion", "precio")) {
            if (!cols.containsKey(req)) {
                throw new IllegalArgumentException("Archivo ilegible o columnas incorrectas: falta la columna '" + req
                        + "' (columnas: codigo, descripcion, precio, tipo, unidad)");
            }
        }
        return cols;
    }

    private static String celda(CSVRecord r, Map<String, Integer> cols, String nombre) {
        Integer i = cols.get(nombre);
        return i == null || i >= r.size() ? null : r.get(i);
    }

    private static boolean isBlank(String s) {
        return s == null || s.isBlank();
    }

    /** Acepta nombre del enum y abreviaturas (MAT, MO, EQ, TR, "MANO DE OBRA"). Null si no se reconoce. */
    static TipoInsumo parseTipo(String raw) {
        String t = raw.trim().toUpperCase(Locale.ROOT).replace('_', ' ');
        return switch (t) {
            case "MATERIAL", "MAT" -> TipoInsumo.MATERIAL;
            case "MANO OBRA", "MANO DE OBRA", "MO" -> TipoInsumo.MANO_OBRA;
            case "EQUIPO", "EQ" -> TipoInsumo.EQUIPO;
            case "TRANSPORTE", "TR" -> TipoInsumo.TRANSPORTE;
            default -> null;
        };
    }

    private static FilaInsumo validarFila(
            String codigo,
            String tipoRaw,
            String descripcion,
            String unidad,
            String precio,
            boolean comaDecimal,
            Set<String> vistos) {
        if (isBlank(codigo)) {
            return FilaInsumo.error("codigo", "Código requerido");
        }
        if (codigo.length() > CODIGO_MAX) {
            return FilaInsumo.error("codigo", "Código excede " + CODIGO_MAX + " caracteres");
        }
        if (isBlank(descripcion)) {
            return FilaInsumo.error("descripcion", "Descripción requerida");
        }
        TipoInsumo tipo = TipoInsumo.MATERIAL;
        if (!isBlank(tipoRaw)) {
            tipo = parseTipo(tipoRaw);
            if (tipo == null) {
                return FilaInsumo.error("tipo", "Tipo no reconocido: use MATERIAL, MANO_OBRA, EQUIPO o TRANSPORTE");
            }
        }
        if (!vistos.add(codigo)) {
            return FilaInsumo.error("codigo", "Código duplicado dentro del archivo");
        }
        if (comaDecimal && precio != null) {
            if (precio.contains(",") && precio.contains(".")
                    || MILES.matcher(precio.trim()).matches()) {
                return FilaInsumo.error(
                        "precio", "Precio ambiguo: escríbalo sin separador de miles y con coma decimal (1234,50)");
            }
            precio = precio.replace(',', '.');
        }
        BigDecimal precioDec;
        try {
            precioDec = new BigDecimal(precio == null ? "" : precio.trim());
        } catch (Exception e) {
            return FilaInsumo.error("precio", "Precio no es un número válido");
        }
        if (precioDec.compareTo(BigDecimal.ZERO) <= 0) {
            return FilaInsumo.error("precio", "Precio debe ser mayor a 0");
        }
        // Se redondea como la columna NUMERIC(14,6): lo que valide aquí es lo que se guarda.
        if (precioDec.scale() > PRECIO_DECIMALES) {
            precioDec = precioDec.setScale(PRECIO_DECIMALES, RoundingMode.HALF_UP);
            if (precioDec.signum() == 0) {
                return FilaInsumo.error("precio", "Precio demasiado pequeño: con 6 decimales es 0");
            }
        }
        if ((long) precioDec.precision() - precioDec.scale() > PRECIO_ENTEROS_MAX) {
            return FilaInsumo.error("precio", "Precio excede " + PRECIO_ENTEROS_MAX + " dígitos enteros");
        }
        String unidadFinal;
        if (TipoInsumo.esUnidadFijaH(tipo)) {
            if (!isBlank(unidad) && !"h".equalsIgnoreCase(unidad)) {
                return FilaInsumo.error("unidad", "Para " + tipo + " la unidad debe ser 'h'");
            }
            unidadFinal = "h";
        } else {
            if (isBlank(unidad)) {
                return FilaInsumo.error("unidad", "Unidad requerida");
            }
            if (unidad.length() > UNIDAD_MAX) {
                return FilaInsumo.error("unidad", "Unidad excede " + UNIDAD_MAX + " caracteres");
            }
            unidadFinal = unidad;
        }
        return new FilaInsumo(codigo, tipo, descripcion, unidadFinal, precioDec, null, null);
    }
}
