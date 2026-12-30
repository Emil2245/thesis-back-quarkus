package ec.uce.propuestas.documentos.render;

import static ec.uce.propuestas.documentos.render.CronogramaFixtures.percentages;
import static ec.uce.propuestas.documentos.render.CronogramaFixtures.row;
import static ec.uce.propuestas.documentos.render.CronogramaFixtures.sheet;
import static ec.uce.propuestas.documentos.render.CronogramaFixtures.xlsx;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import ec.uce.propuestas.documentos.contract.CronogramaProjectionV1.Chapter;
import ec.uce.propuestas.documentos.contract.CronogramaProjectionV1.Sheet;
import ec.uce.propuestas.documentos.contract.CronogramaProjectionV1.SheetRow;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.PrintSetup;
import org.apache.poi.xssf.usermodel.XSSFCell;
import org.apache.poi.xssf.usermodel.XSSFSheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;

/**
 * Cronograma XLSX format coverage ported in stage 05 from Core's retired {@code CronogramaXlsxWriterTest}
 * (Plan 031 TC_P37_20/21/23/24, NFR-PER-02), {@code CronogramaConformidadChkTest} (CHK-22/28/34) and the
 * 52-period evidence of {@code CronogramaPdfWriterTest}. Characterization tests: the renderer already exists.
 */
class CronogramaXlsxFormatTest {

    private static XSSFWorkbook render(Sheet sheet) throws IOException {
        return new XSSFWorkbook(new ByteArrayInputStream(CronogramaXlsxRenderer.renderizar(xlsx(sheet))));
    }

    private static Sheet base() {
        var first = row(
                "1.1",
                "R1",
                "Rubro uno",
                "u",
                "1.000000",
                "1.000000",
                "1.000000",
                "50.0000",
                percentages("50.0000", "50.0000", null, null),
                Map.of(1, "0.500000", 2, "0.500000"));
        var second = row(
                "1.2",
                "R2",
                "Rubro dos",
                "u",
                "1.000000",
                "2.000000",
                "2.000000",
                "50.0000",
                percentages(null, null, "50.0000", "50.0000"),
                Map.of(3, "0.500000", 4, "0.500000"));
        return sheet("PROYECTO-1", "Proyecto Demo", 4, List.of(first, second));
    }

    /** CHK-22/28/34 fixture: two chapters, institution, two months. */
    private static Sheet chk(int moneyPrecision, int percentagePrecision) {
        var first = row(
                "1.1",
                "R1",
                "Rubro uno",
                "m2",
                "2.345678",
                "1568.308000",
                "3678.646143",
                "75.1234",
                percentages("50.0000", "25.1234"),
                Map.of(1, "1839.323071", 2, "1839.323072"));
        var second = row(
                "2.1",
                "R2",
                "Rubro dos",
                "u",
                "1.000000",
                "1217.123456",
                "1217.123456",
                "24.8766",
                percentages("0.0000", "24.8766"),
                Map.of(1, "0.000000", 2, "1217.123456"));
        var chapters = List.of(
                new Chapter("1", "Obras preliminares", "3678.646143", 0),
                new Chapter("2", "Estructura", "1217.123456", 1));
        return sheet(
                "TULCAN",
                "Cetro Médico Tulcán",
                2023,
                "MES",
                2,
                "2023-02-06",
                List.of(first, second),
                chapters,
                "IESS",
                "Dirección Provincial Carchi",
                moneyPrecision,
                percentagePrecision);
    }

    private static String text(XSSFSheet sheet) {
        var sb = new StringBuilder();
        for (var row : sheet) for (var cell : row) sb.append(cell).append('\n');
        return sb.toString();
    }

    @Test
    void TC_P37_20_validWorkbookWithCanonicalTitleIdentityAndSummaryRows() throws Exception {
        try (var wb = render(base())) {
            var sh = wb.getSheetAt(0);
            assertNotNull(sh);
            assertTrue(sh.getRow(0).getCell(0).getStringCellValue().contains("CRONOGRAMA VALORADO DE TRABAJOS"));
            String text = text(sh);
            assertTrue(text.contains("Proyecto Demo"));
            for (String label :
                    List.of("INVERSIÓN SEMANAL", "AVANCE PARCIAL EN %", "INVERSIÓN ACUMULADA", "AVANCE ACUMULADO EN %"))
                assertTrue(text.contains(label), label);
        }
    }

    @Test
    void TC_P37_21_fixedColumnsThenOnePeriodColumnInOrder() throws Exception {
        try (var wb = render(base())) {
            var header = wb.getSheetAt(0).getRow(3);
            var columns = new ArrayList<String>();
            for (var cell : header) columns.add(cell.getStringCellValue());
            assertEquals(
                    List.of(
                            "Ítem",
                            "Código",
                            "Descripción",
                            "Unidad",
                            "Cantidad",
                            "P.Unitario",
                            "P.Total",
                            "Peso (%)",
                            "Semana 1",
                            "Semana 2",
                            "Semana 3",
                            "Semana 4"),
                    columns);
        }
    }

    @Test
    void TC_P37_23_sheetNameSanitizedWithoutPathTraversalOrLongNumbers() throws Exception {
        try (var wb = render(sheet("../../etc/passwd", "Proyecto/./Demo", 1, List.of()))) {
            String name = wb.getSheetName(0);
            assertFalse(name.contains("/"), name);
            assertFalse(name.contains(".."), name);
            assertFalse(name.matches(".*\\d{6,}.*"), name);
            assertTrue(name.length() <= 31, name);
        }
    }

    @Test
    void elNombreDeHojaSiempreEsValidoParaExcel() throws Exception {
        var esperados = new LinkedHashMap<String, String>();
        esperados.put("'QUOTE'", "QUOTE");
        esperados.put("' 'x' '", "x");
        esperados.put("'", "Cronograma");
        esperados.put("History", "History_");
        esperados.put("a\u0007b", "a b");
        esperados.put("X".repeat(30) + "'fin", "X".repeat(30));
        for (var caso : esperados.entrySet())
            try (var wb = render(sheet(caso.getKey(), "Proyecto", 1, List.of()))) {
                assertEquals(caso.getValue(), wb.getSheetName(0));
            }
    }

    @Test
    void TC_P37_24_formulaLikeTextStaysAsPlainText() throws Exception {
        var hostile = row(
                "=SUM(A1:A2)",
                "=1+1",
                "+CMD|/C calc!A0",
                "u",
                "1.000000",
                "1.000000",
                "1.000000",
                "100.0000",
                percentages((String) null),
                Map.of());
        try (var wb = render(sheet("PROYECTO-X", "Demo Formula Injection", 1, List.of(hostile)))) {
            var row = wb.getSheetAt(0).getRow(4);
            assertEquals("=SUM(A1:A2)", row.getCell(0).getStringCellValue());
            assertEquals("=1+1", row.getCell(1).getStringCellValue());
            assertEquals("+CMD|/C calc!A0", row.getCell(2).getStringCellValue());
            for (var r : wb.getSheetAt(0))
                for (var cell : r) assertFalse(cell.getCellType() == CellType.FORMULA, "no formula cells");
        }
    }

    @Test
    void rowsAreWrittenInCapturedOrderNotLexicographically() throws Exception {
        var rows = new ArrayList<SheetRow>();
        var items = new ArrayList<String>();
        for (int i = 1; i <= 12; i++) {
            items.add("1." + i);
            rows.add(row(
                    "1." + i,
                    "R" + i,
                    "Rubro " + i,
                    "u",
                    "1.000000",
                    "1.000000",
                    "1.000000",
                    "1.0000",
                    percentages("1.0000"),
                    Map.of(1, "1.000000")));
        }
        try (var wb = render(sheet("ORDEN", "Orden natural", 1, rows))) {
            var sh = wb.getSheetAt(0);
            var printed = new ArrayList<String>();
            for (int r = 4; r < 4 + 12; r++) printed.add(sh.getRow(r).getCell(0).getStringCellValue());
            assertEquals(items, printed);
        }
    }

    @Test
    void CHK_22_chapterRowsGroupWithoutActivityData() throws Exception {
        try (var wb = render(chk(2, 4))) {
            var sh = wb.getSheetAt(0);
            var col = new ArrayList<String>();
            for (var row : sh)
                col.add(row.getCell(0) == null ? "" : row.getCell(0).getStringCellValue());
            assertEquals(List.of("Cap. 1", "1.1", "Cap. 2", "2.1"), col.subList(4, 8));
            var chapter = sh.getRow(4);
            assertEquals("Obras preliminares", chapter.getCell(2).getStringCellValue());
            assertEquals(3678.646143, chapter.getCell(6).getNumericCellValue(), 1e-9);
            for (int c : new int[] {1, 3, 4, 5, 7, 8, 9}) {
                var cell = chapter.getCell(c);
                assertTrue(cell == null || cell.getCellType() != CellType.NUMERIC, "col " + c);
            }
        }
    }

    @Test
    void CHK_28_headerTracesInstitution() throws Exception {
        try (var wb = render(chk(2, 4))) {
            assertEquals(
                    "Institución: IESS · Dirección Provincial Carchi",
                    wb.getSheetAt(0).getRow(2).getCell(0).getStringCellValue());
        }
    }

    @Test
    void CHK_34_cellFormatFollowsDisplayPrecisionWithoutChangingValue() throws Exception {
        for (int money : new int[] {2, 3}) {
            try (var wb = render(chk(money, 4))) {
                var sh = wb.getSheetAt(0);
                String moneyFormat = money == 2 ? "0.00" : "0.000";
                var row = sh.getRow(5);
                assertEquals(
                        moneyFormat + "#".repeat(6 - money),
                        row.getCell(4).getCellStyle().getDataFormatString());
                for (int c : new int[] {5, 6})
                    assertEquals(moneyFormat, row.getCell(c).getCellStyle().getDataFormatString(), "col " + c);
                assertEquals("0.0000", row.getCell(7).getCellStyle().getDataFormatString());
                assertEquals(moneyFormat, row.getCell(8).getCellStyle().getDataFormatString());
                assertEquals(1568.308, row.getCell(5).getNumericCellValue(), 1e-9);
                int summary = 4 + 2 + 2;
                String[] labels = {
                    "INVERSIÓN MENSUAL", "AVANCE PARCIAL EN %", "INVERSIÓN ACUMULADA", "AVANCE ACUMULADO EN %"
                };
                for (int i = 0; i < labels.length; i++) {
                    var line = sh.getRow(summary + i);
                    assertEquals(labels[i], line.getCell(0).getStringCellValue());
                    assertEquals(
                            i % 2 == 0 ? moneyFormat : "0.00",
                            line.getCell(8).getCellStyle().getDataFormatString());
                }
            }
        }
    }

    @Test
    void fiftyTwoWeeksKeepExactRawValuesForEveryRowAndSummarySeries() throws Exception {
        var rows = CronogramaPdfFormatTest.fiftyTwoWeekRows();
        var sheet = sheet("APU05-CRONO", "Evidencia 52 semanas", 52, rows);
        var expected = CronogramaPdfFormatTest.fiftyTwoWeekSeries();
        assertEquals(expected.get(0), sheet.totals().partialPercentage());
        assertEquals(expected.get(1), sheet.totals().accumulatedPercentage());
        assertEquals(expected.get(2), sheet.totals().partialAmount());
        assertEquals(expected.get(3), sheet.totals().accumulatedAmount());
        try (var wb = render(sheet)) {
            var sh = wb.getSheetAt(0);
            for (int period = 0; period < 52; period++) {
                assertEquals(
                        "Semana " + (period + 1),
                        sh.getRow(3).getCell(8 + period).getStringCellValue());
                for (int r = 0; r < 50; r++) {
                    int column = period + 1;
                    String amount = rows.get(r).amountByPeriod().stream()
                            .filter(a -> a.period() == column)
                            .map(a -> a.value())
                            .findFirst()
                            .orElse(null);
                    var cell = (XSSFCell) sh.getRow(4 + r).getCell(8 + period);
                    if (amount == null) {
                        assertEquals("", cell.getStringCellValue(), "inactive period stays empty");
                    } else {
                        assertEquals(0, new BigDecimal(amount).compareTo(new BigDecimal(cell.getRawValue())));
                    }
                }
                int[] line = {55, 57, 54, 56}; // % parcial, % acumulado, inversión, inversión acumulada
                for (int series = 0; series < 4; series++) {
                    var cell = (XSSFCell) sh.getRow(line[series]).getCell(8 + period);
                    assertEquals(
                            0,
                            new BigDecimal(expected.get(series).get(period))
                                    .compareTo(new BigDecimal(cell.getRawValue())));
                }
            }
        }
    }

    @Test
    void NFR_PER_02_twoHundredRowsTwelvePeriodsUnderFiveSeconds() {
        int rubros = 200;
        int periods = 12;
        String weight = new BigDecimal("100.0000")
                .divide(new BigDecimal(rubros), 4, RoundingMode.HALF_UP)
                .toPlainString();
        String pct = new BigDecimal("100.0000")
                .divide(new BigDecimal(periods), 4, RoundingMode.HALF_UP)
                .toPlainString();
        String amount = new BigDecimal("100.000000")
                .divide(new BigDecimal(periods), 6, RoundingMode.HALF_UP)
                .toPlainString();
        var rows = new ArrayList<SheetRow>();
        for (int i = 0; i < rubros; i++) {
            var amounts = new LinkedHashMap<Integer, String>();
            for (int p = 1; p <= periods; p++) amounts.put(p, amount);
            rows.add(row(
                    "1." + (i + 1),
                    "R-" + (i + 1),
                    "Rubro " + (i + 1),
                    "u",
                    "1.000000",
                    "100.000000",
                    "100.000000",
                    weight,
                    new ArrayList<>(Collections.nCopies(periods, pct)),
                    amounts));
        }
        long start = System.nanoTime();
        byte[] bytes =
                CronogramaXlsxRenderer.renderizar(xlsx(sheet("P31-PERF", "Performance 200 rubros", periods, rows)));
        long millis = (System.nanoTime() - start) / 1_000_000L;
        assertTrue(millis < 5_000L, "NFR-PER-02 <5s, took " + millis + "ms");
        assertTrue(bytes.length > 10_000, "200-row XLSX should exceed 10KB, was " + bytes.length);
    }

    /** 298 rubros, como la obra de Tulcán: nombre, institución y una descripción largos. */
    private static Sheet larga(int periods) {
        var rows = new ArrayList<SheetRow>();
        for (int i = 1; i <= 298; i++) {
            int period = (i - 1) % periods;
            var pct = new String[periods];
            pct[period] = "0.3356";
            rows.add(row(
                    "1." + i,
                    "R" + i,
                    i == 1 ? LARGO : "Rubro " + i,
                    "u",
                    "1.000000",
                    "1325.890000",
                    "1325.890000",
                    "0.3356",
                    percentages(pct),
                    Map.of(period + 1, "1325.890000")));
        }
        return sheet(
                "LARGA",
                LARGO + LARGO,
                2026,
                periods > 12 ? "SEMANA" : "MES",
                periods,
                "2026-01-01",
                rows,
                List.of(new Chapter("1", LARGO, "395115.220000", 0)),
                LARGO,
                "Dirección Provincial",
                2,
                4);
    }

    private static final String LARGO = "Construcción de la estancia académica, bloque de aulas, infraestructura "
            + "hidrosanitaria y vía de acceso al centro experimental, incluye equipamiento. ";

    private static double ancho(XSSFSheet sh, int column) {
        return sh.getColumnWidth(column) / 256.0;
    }

    @Test
    void losTextosLargosNoEnsanchanLasColumnas() throws Exception {
        try (var wb = render(larga(6))) {
            var sh = wb.getSheetAt(0);
            assertTrue(ancho(sh, 0) <= 12, "Ítem mide " + ancho(sh, 0));
            assertTrue(ancho(sh, 2) <= 50, "Descripción mide " + ancho(sh, 2));
            // Las descripciones y los títulos bajan de renglón y la fila tiene alto para todos ellos.
            for (int r : new int[] {1, 4, 5}) {
                var cell = sh.getRow(r).getCell(r == 1 ? 0 : 2);
                double width = r == 1 ? totalWidth(sh, 14) : ancho(sh, 2);
                assertTrue(cell.getCellStyle().getWrapText(), "fila " + r);
                double lines = Math.ceil(cell.getStringCellValue().length() / (width * 1.2));
                assertTrue(sh.getRow(r).getHeightInPoints() >= lines * 14.4, "fila " + r);
            }
            assertTrue(sh.getRow(5).getHeightInPoints() > sh.getRow(6).getHeightInPoints());
        }
    }

    private static double totalWidth(XSSFSheet sh, int columns) {
        double sum = 0;
        for (int c = 0; c < columns; c++) sum += ancho(sh, c);
        return sum;
    }

    @Test
    void titulosYRotulosDelPieSeCombinanSinTaparValores() throws Exception {
        var sheet = larga(6);
        try (var wb = render(sheet)) {
            var sh = wb.getSheetAt(0);
            var merged = new ArrayList<String>();
            for (var region : sh.getMergedRegions()) merged.add(region.formatAsString());
            int pie = 4 + 1 + 298 + 1;
            assertEquals(
                    List.of(
                            "A1:N1",
                            "A2:N2",
                            "A3:N3",
                            "A" + pie + ":C" + pie,
                            "A" + (pie + 1) + ":C" + (pie + 1),
                            "A" + (pie + 2) + ":C" + (pie + 2),
                            "A" + (pie + 3) + ":C" + (pie + 3)),
                    merged);
            var totals = sheet.totals();
            var series = List.of(
                    totals.partialAmount(),
                    totals.partialPercentage(),
                    totals.accumulatedAmount(),
                    totals.accumulatedPercentage());
            for (int line = 0; line < 4; line++)
                for (int period = 0; period < 6; period++)
                    assertEquals(
                            series.get(line).get(period),
                            sh.getRow(pie - 1 + line).getCell(8 + period).getRawValue());
        }
    }

    @Test
    void seImprimeEnA4HorizontalAUnaPaginaDeAncho() throws Exception {
        for (int periods : new int[] {6, 12})
            try (var wb = render(larga(periods))) {
                var sh = wb.getSheetAt(0);
                var print = sh.getPrintSetup();
                assertTrue(print.getLandscape());
                assertEquals(PrintSetup.A4_PAPERSIZE, print.getPaperSize());
                assertTrue(sh.getFitToPage());
                assertEquals(1, print.getFitWidth());
                assertEquals(0, print.getFitHeight());
                assertEquals("4:4", sh.getRepeatingRows().formatAsString());
                assertEquals("Página &P de &N", sh.getFooter().getCenter());
            }
    }

    /** A una página de ancho, 52 semanas saldrían al 20 %: se reparten y cada hoja repite de qué rubro habla. */
    @Test
    void cincuentaYDosSemanasSeRepartenEnHojasLegibles() throws Exception {
        try (var wb = render(larga(52))) {
            var sh = wb.getSheetAt(0);
            assertFalse(sh.getFitToPage());
            assertEquals(55, sh.getPrintSetup().getScale());
            assertEquals("4:4", sh.getRepeatingRows().formatAsString());
            assertEquals("A:C", sh.getRepeatingColumns().formatAsString());
            for (var region : sh.getMergedRegions()) assertTrue(region.getLastColumn() <= 2, region.formatAsString());
            int from = 0;
            double repeated = totalWidth(sh, 3);
            var breaks = new ArrayList<Integer>();
            for (int b : sh.getColumnBreaks()) breaks.add(b);
            Collections.sort(breaks);
            breaks.add(59);
            assertEquals(4, breaks.size());
            for (int last : breaks) {
                double width = from == 0 ? 0 : repeated;
                for (int c = from; c <= last; c++) width += ancho(sh, c);
                assertTrue(width <= 250, "columnas " + from + "-" + last + ": " + width);
                from = last + 1;
            }
        }
    }

    private static Sheet conPeriodos(String nombre, String descripcion, int periodos) {
        var porcentajes = new ArrayList<String>(Collections.nCopies(periodos, null));
        porcentajes.set(0, "100.0000");
        var fila = row("1.1", "R1", descripcion, "u", "2", "3", "6", "100", porcentajes, Map.of(1, "6.000000"));
        return sheet("COD", nombre, periodos, List.of(fila));
    }

    /** El encabezado queda a la vista siempre; las columnas, solo si los títulos combinados no se cortan. */
    @Test
    void elEncabezadoQuedaFijoConPocosYConMuchosPeriodos() throws Exception {
        for (int periodos : new int[] {1, 12, 14, 52}) {
            try (var wb = render(conPeriodos("Proyecto", "Rubro", periodos))) {
                var sh = wb.getSheetAt(0);
                var panel = sh.getPaneInformation();
                assertNotNull(panel, periodos + " períodos");
                assertEquals(4, panel.getHorizontalSplitPosition(), periodos + " períodos");
                assertTrue(panel.isFreezePane());
                int columnas = panel.getVerticalSplitPosition();
                for (var region : sh.getMergedRegions())
                    assertTrue(
                            columnas == 0 || region.getLastColumn() < columnas,
                            periodos + " períodos: el panel corta " + region.formatAsString());
            }
        }
    }

    /** Las filas fijas dejan sitio a la tabla aunque el nombre no tenga fin; uno de 150 caracteres sale entero. */
    @Test
    void unNombreLarguisimoNoLlenaLaPantallaConFilasFijas() throws Exception {
        String real = "Construcción de la estancia académica ".repeat(4).strip();
        assertTrue(real.length() >= 150);
        for (int periodos : new int[] {1, 52}) {
            try (var wb = render(conPeriodos(real, "Rubro", periodos))) {
                String texto = wb.getSheetAt(0).getRow(1).getCell(0).getStringCellValue();
                assertTrue(texto.contains("Proyecto: " + real + "  ·"), texto);
            }
            for (String enorme : List.of("Construcción ".repeat(300), "Línea\n".repeat(300)))
                try (var wb = render(conPeriodos(enorme, "Rubro", periodos))) {
                    var sh = wb.getSheetAt(0);
                    float fijas = 0;
                    for (int r = 0; r < 4; r++) fijas += sh.getRow(r).getHeightInPoints();
                    assertTrue(fijas <= 200, "alto de las filas fijas " + fijas);
                    String texto = sh.getRow(1).getCell(0).getStringCellValue();
                    assertTrue(texto.contains("…  ·  Código: COD  ·  Año: 2026"), texto);
                }
        }
    }

    /** Excel no pasa de 409 puntos por fila: lo que no cabe sigue en filas sin importes, como en el presupuesto. */
    @Test
    void unaDescripcionEnormeSaleEnteraEnFilasDeContinuacion() throws Exception {
        String enorme = "Excavación a máquina con desalojo ".repeat(100) + "FIN";
        try (var wb = render(conPeriodos("Proyecto", enorme, 12))) {
            var sh = wb.getSheetAt(0);
            var texto = new StringBuilder();
            int filas = 0;
            int importes = 0;
            for (int r = 4; !sh.getRow(r).getCell(0).getStringCellValue().startsWith("INVERSIÓN"); r++) {
                var fila = sh.getRow(r);
                texto.append(fila.getCell(2).getStringCellValue());
                assertTrue(
                        HojaExcel.alto(fila.getCell(2).getStringCellValue(), sh.getColumnWidth(2) / 256)
                                <= fila.getHeightInPoints(),
                        "fila " + r);
                assertTrue(fila.getHeightInPoints() < 409, "fila " + r);
                for (var celda : fila) if (celda.getCellType() == CellType.NUMERIC) importes++;
                filas++;
            }
            assertTrue(filas > 1);
            assertEquals(enorme, texto.toString());
            assertEquals(5, importes, "cantidad, precio, total, peso y un período, una sola vez");
        }
        try (var wb = render(conPeriodos("Proyecto", "Excavación a máquina con desalojo ".repeat(25), 12))) {
            assertTrue(
                    wb.getSheetAt(0).getRow(5).getCell(0).getStringCellValue().startsWith("INVERSIÓN"),
                    "850 caracteres caben en una fila");
        }
    }
}
