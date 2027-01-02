package ec.uce.propuestas.documentos.render;

import static ec.uce.propuestas.documentos.render.Projections.id;
import static ec.uce.propuestas.documentos.render.Projections.load;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import ec.uce.propuestas.documentos.contract.DocumentProjectionV1;
import ec.uce.propuestas.documentos.contract.DocumentProjectionV1.Capitulo;
import ec.uce.propuestas.documentos.contract.DocumentProjectionV1.Display;
import ec.uce.propuestas.documentos.contract.DocumentProjectionV1.Rubro;
import ec.uce.propuestas.documentos.contract.DocumentProjectionV1.Snapshot;
import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.IntFunction;
import java.util.regex.Pattern;
import java.util.stream.IntStream;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFCell;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;

/** Última columna de la tabla 1.5 del modelo de 2026: el peso que envía Core, sin recalcularlo (plan 067). */
class PesoRelativoTest {
    private static final String CABECERA = "Peso relativo (%)";
    private static final List<String> ORIENTACIONES = List.of("vertical", "horizontal");

    @Test
    void elExcelGuardaElPesoCompletoYLoMuestraConLosDecimalesDePorcentaje() throws Exception {
        var documento = documento("xlsx", 4, "100", "33.33335000", "66.66665000");
        try (var libro = libro(documento)) {
            var hoja = libro.getSheetAt(0);
            var formato = new DataFormatter(Locale.US);
            int fila = cabecera(hoja);
            assertEquals(CABECERA, hoja.getRow(fila).getCell(7).getStringCellValue());
            assertEquals(CellType.BLANK, hoja.getRow(fila + 1).getCell(7).getCellType(), "capítulo");
            var peso = hoja.getRow(fila + 2).getCell(7);
            assertEquals("33.33335000", ((XSSFCell) peso).getRawValue());
            assertEquals("0.0000", peso.getCellStyle().getDataFormatString());
            assertEquals("33.3334", formato.formatCellValue(peso), "medio hacia arriba");
            var total = hoja.getRow(fila + 4);
            assertEquals("TOTAL", total.getCell(0).getStringCellValue());
            assertEquals("100.0000", formato.formatCellValue(total.getCell(7)));
            assertTrue(libro.getPrintArea(0).contains("$H$"), libro.getPrintArea(0));
            // El total queda en su columna: se combinan las anteriores.
            assertTrue(hoja.getMergedRegions().stream()
                    .anyMatch(r -> r.getFirstRow() == total.getRowNum() && r.getLastColumn() == 5));
            // Lo que va a todo el ancho llega a la última columna.
            assertTrue(hoja.getMergedRegions().stream()
                    .filter(r -> r.getFirstRow() != total.getRowNum())
                    .allMatch(r -> r.getLastColumn() == 7));
            // La cabecera cabe en un renglón de su columna.
            assertEquals(1, HojaExcel.lineas(CABECERA, hoja.getColumnWidth(7) / 256 * 92 / 100));
        }
    }

    @Test
    void elPdfLoImprimeConLosDecimalesDePorcentajeEnLasDosOrientaciones() throws Exception {
        for (String orientacion : ORIENTACIONES) {
            String texto = pdf(documento("pdf-" + orientacion, 4, "100", "33.33335000", "66.66665000"));
            assertTrue(unaLinea(texto).contains("P.Total " + CABECERA), texto);
            assertTrue(texto.contains("33.3334"), texto);
            assertTrue(texto.contains("66.6667"), texto);
            assertTrue(unaLinea(texto).contains("TOTAL 100.00 100.0000"), texto);
            assertTrue(pdf(documento("pdf-" + orientacion, 0, "100", "100.00000000"))
                    .contains("TOTAL 100.00 100"));
        }
    }

    @Test
    void unSoloRubroPesaCienYConTotalCeroTodosPesanCero() throws Exception {
        for (var caso : List.of(List.of("100", "100.00000000", "100.0000"), List.of("0", "0.00000000", "0.0000"))) {
            try (var libro = libro(documento("xlsx", 4, caso.get(0), caso.get(1)))) {
                var hoja = libro.getSheetAt(0);
                int fila = cabecera(hoja);
                for (int f : new int[] {fila + 2, fila + 3})
                    assertEquals(
                            caso.get(2),
                            new DataFormatter(Locale.US)
                                    .formatCellValue(hoja.getRow(f).getCell(7)));
            }
            String texto = unaLinea(pdf(documento("pdf-vertical", 4, caso.get(0), caso.get(1))));
            assertTrue(texto.contains("TOTAL " + caso.get(0) + ".00 " + caso.get(2)), texto);
        }
    }

    @Test
    void elTotalSumaTambienLosSubcapitulos() {
        var hijo = new Capitulo(id(2), "1.1", "Hijo", (short) 1, BigDecimal.TEN, List.of(), List.of(rubro("60")));
        var raiz = new Capitulo(id(1), "1", "Raíz", (short) 1, BigDecimal.TEN, List.of(hijo), List.of(rubro("40")));
        assertEquals(new BigDecimal("100"), PiePresupuesto.pesoTotal(List.of(raiz)));
    }

    private static Rubro rubro(String peso) {
        return new Rubro(
                id(3),
                id(4),
                "1",
                "A",
                "Rubro",
                "u",
                BigDecimal.ONE,
                BigDecimal.ONE,
                BigDecimal.ONE,
                new BigDecimal(peso));
    }

    /** Un Core anterior no envía el campo: la columna sale, vacía, y no se suma lo que falta. */
    @Test
    void sinElCampoLaColumnaSaleVacia() throws Exception {
        for (String[] pesos : new String[][] {{null, null}, {"40.00000000", null}}) {
            try (var libro = libro(documento("xlsx", 4, "100", pesos))) {
                var hoja = libro.getSheetAt(0);
                int fila = cabecera(hoja);
                assertEquals(CABECERA, hoja.getRow(fila).getCell(7).getStringCellValue());
                assertEquals(CellType.BLANK, hoja.getRow(fila + 3).getCell(7).getCellType());
                assertEquals(CellType.BLANK, hoja.getRow(fila + 4).getCell(7).getCellType(), "total");
            }
            String texto = unaLinea(pdf(documento("pdf-vertical", 4, "100", pesos)));
            assertTrue(texto.contains(CABECERA), texto);
            assertTrue(texto.contains("TOTAL 100.00 PRECIO TOTAL"), texto);
        }
        // JSON de antes del plan 067.
        try (var libro = libro(load("presupuesto-hostil-xlsx"))) {
            var hoja = libro.getSheetAt(0);
            for (int f = cabecera(hoja) + 1; f <= hoja.getLastRowNum(); f++) {
                Cell celda = hoja.getRow(f).getCell(7);
                assertTrue(celda == null || celda.getCellType() == CellType.BLANK, "fila " + f);
            }
        }
    }

    @Test
    void unaDescripcionEnVariasFilasLlevaElPesoUnaSolaVez() throws Exception {
        String larga = "INICIO " + "excavación a mano en suelo sin clasificar ".repeat(60) + "FIN";
        IntFunction<Rubro> rubro = i -> rubro(i, larga, "100", "98.76543210");
        try (var libro = libro(con("xlsx", 4, "100", List.of(rubro.apply(1))))) {
            var hoja = libro.getSheetAt(0);
            int fila = cabecera(hoja) + 2;
            assertEquals(CellType.NUMERIC, hoja.getRow(fila).getCell(7).getCellType());
            assertEquals("(continuación)", hoja.getRow(fila + 1).getCell(0).getStringCellValue());
            for (int f = fila + 1;
                    "(continuación)".equals(hoja.getRow(f).getCell(0).getStringCellValue());
                    f++) assertEquals(CellType.BLANK, hoja.getRow(f).getCell(7).getCellType());
        }
        for (String orientacion : ORIENTACIONES) {
            String texto = pdf(con("pdf-" + orientacion, 4, "100", List.of(rubro.apply(1))));
            assertEquals(2, veces(texto, "98.7654"), "el rubro y el TOTAL");
            assertTrue(texto.contains("FIN"), orientacion);
        }
    }

    @Test
    void con818RubrosSeLeeEnteroEnCadaHoja() throws Exception {
        // 817 de 0.12210012 y el primero con lo que falta.
        BigDecimal peso = new BigDecimal("0.12210012");
        BigDecimal primero = new BigDecimal("100").subtract(peso.multiply(new BigDecimal("817")));
        var rubros = IntStream.rangeClosed(1, 818)
                .mapToObj(i -> rubro(i, "Rubro" + i + "X", "123456.123456", (i == 1 ? primero : peso).toPlainString()))
                .toList();
        try (var libro = libro(con("xlsx", 4, "99999999.99", rubros))) {
            var hoja = libro.getSheetAt(0);
            int total = cabecera(hoja) + 820;
            assertEquals("TOTAL", hoja.getRow(total).getCell(0).getStringCellValue());
            assertEquals("100.00000000", ((XSSFCell) hoja.getRow(total).getCell(7)).getRawValue());
        }
        for (String orientacion : ORIENTACIONES) {
            try (var pdf = Loader.loadPDF(
                    PresupuestoPdfRenderer.renderizar(con("pdf-" + orientacion, 4, "99999999.99", rubros)))) {
                var todo = new StringBuilder();
                for (int p = 1; p <= pdf.getNumberOfPages(); p++) {
                    var lector = new PDFTextStripper();
                    lector.setSortByPosition(true);
                    lector.setStartPage(p);
                    lector.setEndPage(p);
                    String hoja = lector.getText(pdf);
                    if (hoja.contains("Rubro")) {
                        assertTrue(hoja.contains("relativo (%)"), orientacion + " " + p + "\n" + hoja);
                    }
                    todo.append(hoja);
                }
                // Cada número entero en su renglón: ni el importe ni el peso se parten.
                assertEquals(817, veces(todo.toString(), "123456.123456 0.1221"), orientacion);
                assertTrue(unaLinea(todo.toString()).contains("TOTAL 99999999.99 100.0000"), orientacion);
            }
        }
    }

    static DocumentProjectionV1 documento(String formato, int decimales, String total, String... pesos) {
        var rubros = new ArrayList<Rubro>();
        for (int i = 0; i < pesos.length; i++) rubros.add(rubro(i + 1, "Rubro", "50", pesos[i]));
        return con(formato, decimales, total, rubros);
    }

    private static Rubro rubro(int n, String descripcion, String precioTotal, String peso) {
        return new Rubro(
                id(100 + n),
                id(2000 + n),
                "1." + n,
                "C" + n,
                descripcion,
                "u",
                BigDecimal.ONE,
                new BigDecimal(precioTotal),
                new BigDecimal(precioTotal),
                peso == null ? null : new BigDecimal(peso));
    }

    private static DocumentProjectionV1 con(String formato, int decimales, String total, List<Rubro> rubros) {
        var d = load("presupuesto-p2-" + formato);
        Snapshot s = d.snapshot();
        var importe = new BigDecimal(total);
        return new DocumentProjectionV1(
                d.schemaVersion(),
                d.documento(),
                d.formato(),
                d.opciones(),
                new Snapshot(
                        s.presupuestoId(),
                        s.version(),
                        s.vigente(),
                        null,
                        importe,
                        s.proyecto(),
                        s.parametros(),
                        new Display(2, decimales),
                        List.of(),
                        List.of(new Capitulo(id(9), "1", "Obra", (short) 1, importe, List.of(), rubros)),
                        s.apus(),
                        s.apuRender()));
    }

    private static XSSFWorkbook libro(DocumentProjectionV1 documento) throws Exception {
        return new XSSFWorkbook(new ByteArrayInputStream(PresupuestoXlsxRenderer.renderizar(documento)));
    }

    private static int cabecera(Sheet hoja) {
        for (var fila : hoja) if ("Ítem".equals(fila.getCell(0).getStringCellValue())) return fila.getRowNum();
        throw new AssertionError("sin cabecera");
    }

    private static String pdf(DocumentProjectionV1 documento) throws Exception {
        try (var pdf = Loader.loadPDF(PresupuestoPdfRenderer.renderizar(documento))) {
            return new PDFTextStripper().getText(pdf);
        }
    }

    private static String unaLinea(String texto) {
        return texto.replaceAll("\\s+", " ");
    }

    private static int veces(String texto, String buscado) {
        return texto.split(Pattern.quote(buscado), -1).length - 1;
    }
}
