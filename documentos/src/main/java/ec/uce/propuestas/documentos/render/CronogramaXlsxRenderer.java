package ec.uce.propuestas.documentos.render;

import ec.uce.propuestas.documentos.contract.CronogramaProjectionV1;
import ec.uce.propuestas.documentos.contract.CronogramaProjectionV1.Sheet;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.FillPatternType;
import org.apache.poi.ss.usermodel.Font;
import org.apache.poi.ss.usermodel.HorizontalAlignment;
import org.apache.poi.ss.usermodel.IndexedColors;
import org.apache.poi.ss.usermodel.PageMargin;
import org.apache.poi.ss.usermodel.PrintSetup;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.VerticalAlignment;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.util.CellRangeAddress;
import org.apache.poi.xssf.usermodel.XSSFCell;
import org.apache.poi.xssf.usermodel.XSSFRow;
import org.apache.poi.xssf.usermodel.XSSFSheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;

/** Renders the captured sheet values without recalculating the schedule. */
public final class CronogramaXlsxRenderer {
    private static final String[] FIJAS = {
        "Ítem", "Código", "Descripción", "Unidad", "Cantidad", "P.Unitario", "P.Total", "Peso (%)"
    };
    /** Ancho mínimo de cada columna fija, en caracteres; crece si un número no cabe. */
    private static final int[] ANCHOS = {9, 12, 44, 9, 10, 11, 11, 10};

    private static final int ANCHO_PERIODO = 11;
    /** Ítem, código y descripción: las que se combinan en el pie y se repiten si el cronograma se reparte. */
    private static final int COLUMNAS_TEXTO = 3;
    /**
     * Ancho, en caracteres, que aún se lee reducido a una A4 horizontal: queda cerca del 50 %, con letra de
     * 5,5 puntos. Alcanza para unos 12 períodos; con más, se reparten en varias hojas.
     */
    private static final int ANCHO_LEGIBLE = 280;

    /** Escala de las hojas cuando los períodos se reparten y caracteres que caben a lo ancho con ella. */
    private static final short ESCALA_REPARTIDA = 55;

    private static final int CARACTERES_POR_HOJA = 250;
    /** Caracteres de cada nombre del encabezado; los reales rondan los 150. */
    private static final int LARGO_IDENTIDAD = 200;

    private CronogramaXlsxRenderer() {}

    public static byte[] renderizar(CronogramaProjectionV1 projection) {
        if (projection == null || !"xlsx".equals(projection.format()) || projection.sheet() == null)
            throw new IllegalArgumentException("Expected XLSX cronograma projection");
        var p = projection.sheet();
        try (var wb = new XSSFWorkbook();
                var output = new ByteArrayOutputStream()) {
            var sh = wb.createSheet(sheetName(p.projectCode(), p.projectName()));
            Font bold = wb.createFont();
            bold.setBold(true);
            Font titleFont = wb.createFont();
            titleFont.setBold(true);
            titleFont.setFontHeightInPoints((short) 16);
            CellStyle title = wb.createCellStyle();
            title.setFont(titleFont);
            title.setAlignment(HorizontalAlignment.CENTER);
            CellStyle identity = wb.createCellStyle();
            identity.setWrapText(true);
            identity.setVerticalAlignment(VerticalAlignment.TOP);
            CellStyle header = wb.createCellStyle();
            header.setFont(bold);
            header.setAlignment(HorizontalAlignment.CENTER);
            header.setFillForegroundColor(IndexedColors.GREY_25_PERCENT.getIndex());
            header.setFillPattern(FillPatternType.SOLID_FOREGROUND);
            HojaExcel.bordes(header);
            CellStyle summary = wb.createCellStyle();
            summary.setFont(bold);
            summary.setFillForegroundColor(IndexedColors.LIGHT_YELLOW.getIndex());
            summary.setFillPattern(FillPatternType.SOLID_FOREGROUND);
            HojaExcel.bordes(summary);
            CellStyle text = wb.createCellStyle();
            HojaExcel.bordes(text);
            text.setVerticalAlignment(VerticalAlignment.TOP);
            CellStyle chapter = wb.createCellStyle();
            chapter.setFont(bold);
            chapter.setFillForegroundColor(IndexedColors.GREY_25_PERCENT.getIndex());
            chapter.setFillPattern(FillPatternType.SOLID_FOREGROUND);
            HojaExcel.bordes(chapter);
            chapter.setVerticalAlignment(VerticalAlignment.TOP);
            CellStyle wrapped = wrapped(wb, text);
            CellStyle wrappedChapter = wrapped(wb, chapter);
            CellStyle money = numeric(wb, text, p.moneyPrecision());
            CellStyle quantity = numeric(wb, text, NumeroImpreso.formatoExcel(p.moneyPrecision()));
            CellStyle unitPrice =
                    p.unitPricePrecision() == p.moneyPrecision() ? money : numeric(wb, text, p.unitPricePrecision());
            CellStyle pct = numeric(wb, text, p.percentagePrecision());
            CellStyle summaryMoney = numeric(wb, summary, p.moneyPrecision());
            CellStyle summaryPct = numeric(wb, summary, PieCronograma.DECIMALES_AVANCE);
            CellStyle chapterMoney = numeric(wb, chapter, p.moneyPrecision());
            int columns = FIJAS.length + p.periodCount();
            int[] widths = widths(p);
            for (int i = 0; i < columns; i++) sh.setColumnWidth(i, widths[i] * 256);
            boolean split = IntStream.of(widths).sum() > ANCHO_LEGIBLE;
            int titleColumns = split ? COLUMNAS_TEXTO : columns;
            int titleWidth = IntStream.of(widths).limit(titleColumns).sum();
            cell(sh.createRow(0), 0, "CRONOGRAMA VALORADO DE TRABAJOS", title);
            sh.getRow(0).setHeightInPoints(24);
            identity(
                    sh.createRow(1),
                    "Proyecto: " + corto(p.projectName()) + "  ·  Código: " + corto(p.projectCode())
                            + "  ·  Año: " + p.year() + "  ·  Unidad: " + p.timeUnit() + "  ·  Períodos: "
                            + p.periodCount()
                            + (p.startDate() == null ? "" : "  ·  Inicio: " + p.startDate()),
                    titleWidth,
                    identity);
            String institution = Stream.of(p.institution(), p.subdirection())
                    .filter(s -> s != null && !s.isBlank())
                    .map(CronogramaXlsxRenderer::corto)
                    .collect(Collectors.joining(" · "));
            identity(
                    sh.createRow(2),
                    institution.isEmpty()
                            ? "Sistema APU — Cronograma Valorado de Trabajos"
                            : "Institución: " + institution,
                    titleWidth,
                    identity);
            for (int i = 0; i < 3; i++) sh.addMergedRegion(new CellRangeAddress(i, i, 0, titleColumns - 1));
            Row headings = sh.createRow(3);
            headings.setHeightInPoints(18);
            for (int i = 0; i < FIJAS.length; i++) cell(headings, i, FIJAS[i], header);
            for (int i = 0; i < p.periodCount(); i++) cell(headings, 8 + i, periodo(p, i), header);
            int index = 4, chapterIndex = 0;
            for (int i = 0; i <= p.rows().size(); i++) {
                while (chapterIndex < p.chapters().size()
                        && p.chapters().get(chapterIndex).beforeRow() <= i) {
                    var c = p.chapters().get(chapterIndex++);
                    XSSFRow row = sh.createRow(index++);
                    var partes = partes(c.description(), widths[2]);
                    textos(row, widths, wrappedChapter, "Cap. " + safe(c.item()), "", partes.getFirst());
                    for (int col = 3; col < columns; col++) cell(row, col, "", chapter);
                    number(row, 6, c.total(), chapterMoney);
                    index = continuacion(sh, index, widths, partes, wrappedChapter);
                }
                if (i == p.rows().size()) break;
                var source = p.rows().get(i);
                XSSFRow row = sh.createRow(index++);
                var partes = partes(source.description(), widths[2]);
                textos(
                        row,
                        widths,
                        wrapped,
                        safe(source.item()),
                        safe(source.code()),
                        partes.getFirst(),
                        safe(source.unit()));
                number(row, 4, source.quantity(), quantity);
                number(row, 5, source.unitPrice(), unitPrice);
                number(row, 6, source.totalPrice(), money);
                number(row, 7, source.weight(), pct);
                for (int j = 0; j < p.periodCount(); j++) cell(row, 8 + j, "", text);
                for (var amount : source.amountByPeriod()) number(row, 7 + amount.period(), amount.value(), money);
                index = continuacion(sh, index, widths, partes, wrapped);
            }
            var totals = p.totals();
            summary(sh, index++, PieCronograma.inversion(p.timeUnit()), totals.partialAmount(), summary, summaryMoney);
            summary(sh, index++, PieCronograma.AVANCE_PARCIAL, totals.partialPercentage(), summary, summaryPct);
            summary(sh, index++, PieCronograma.INVERSION_ACUMULADA, totals.accumulatedAmount(), summary, summaryMoney);
            summary(sh, index, PieCronograma.AVANCE_ACUMULADO, totals.accumulatedPercentage(), summary, summaryPct);
            configurar(sh, widths, split);
            HojaExcel.quitarPuntoSuelto(wb);
            wb.write(output);
            return output.toByteArray();
        } catch (IOException e) {
            throw new RuntimeException("No se pudo generar el XLSX del cronograma", e);
        }
    }

    /** La descripción entera, o en trozos si no se leería en una fila. */
    private static List<String> partes(String description, int width) {
        String text = safe(description);
        return HojaExcel.cabe(text, width) ? List.of(text) : HojaExcel.fragmentos(text);
    }

    /** El resto de una descripción que no cabe en una fila, sin repetir los números. */
    private static int continuacion(XSSFSheet sh, int index, int[] widths, List<String> partes, CellStyle style) {
        for (String parte : partes.subList(1, partes.size())) {
            Row row = sh.createRow(index++);
            textos(row, widths, style, "(cont.)", "", parte);
            for (int col = COLUMNAS_TEXTO; col < widths.length; col++) cell(row, col, "", style);
        }
        return index;
    }

    private static void summary(
            XSSFSheet sheet, int index, String label, List<String> values, CellStyle style, CellStyle numberStyle) {
        XSSFRow row = sheet.createRow(index);
        row.setHeightInPoints(18);
        cell(row, 0, label, style);
        for (int i = 1; i < FIJAS.length; i++) cell(row, i, "", style);
        sheet.addMergedRegion(new CellRangeAddress(index, index, 0, COLUMNAS_TEXTO - 1));
        for (int i = 0; i < values.size(); i++) number(row, i + 8, values.get(i), numberStyle);
    }

    /**
     * Una A4 horizontal de ancho y las de alto que hagan falta. Si así no se leyera ({@link #ANCHO_LEGIBLE}),
     * los períodos se reparten en varias hojas y cada una repite las columnas de texto.
     */
    private static void configurar(XSSFSheet sh, int[] widths, boolean split) {
        var print = sh.getPrintSetup();
        print.setPaperSize(PrintSetup.A4_PAPERSIZE);
        print.setLandscape(true);
        sh.setMargin(PageMargin.LEFT, 0.4);
        sh.setMargin(PageMargin.RIGHT, 0.4);
        sh.setMargin(PageMargin.TOP, 0.5);
        sh.setMargin(PageMargin.BOTTOM, 0.6);
        HojaExcel.numerarPaginas(sh);
        sh.setRepeatingRows(new CellRangeAddress(3, 3, -1, -1));
        // Con títulos combinados a todo lo ancho, fijar columnas los cortaría: solo se fijan si van en las de texto.
        sh.createFreezePane(split ? COLUMNAS_TEXTO : 0, 4);
        if (!split) {
            sh.setFitToPage(true);
            print.setFitWidth((short) 1);
            print.setFitHeight((short) 0);
            return;
        }
        print.setScale(ESCALA_REPARTIDA);
        sh.setRepeatingColumns(new CellRangeAddress(-1, -1, 0, COLUMNAS_TEXTO - 1));
        int repeated = IntStream.of(widths).limit(COLUMNAS_TEXTO).sum();
        int used = IntStream.of(widths).limit(FIJAS.length).sum();
        for (int i = FIJAS.length; i < widths.length; i++) {
            if (used + widths[i] > CARACTERES_POR_HOJA) {
                sh.setColumnBreak(i - 1);
                used = repeated;
            }
            used += widths[i];
        }
    }

    /** Anchos en caracteres. Solo los números ensanchan una columna; un texto largo baja de renglón. */
    private static int[] widths(Sheet p) {
        int[] widths = Arrays.copyOf(ANCHOS, FIJAS.length + p.periodCount());
        Arrays.fill(widths, FIJAS.length, widths.length, ANCHO_PERIODO);
        for (var c : p.chapters()) fit(widths, 6, c.total(), p.moneyPrecision());
        for (var row : p.rows()) {
            if (row.quantity() != null)
                fit(widths, 4, NumeroImpreso.completo(new BigDecimal(row.quantity()), p.moneyPrecision()));
            fit(widths, 5, row.unitPrice(), p.unitPricePrecision());
            fit(widths, 6, row.totalPrice(), p.moneyPrecision());
            fit(widths, 7, row.weight(), p.percentagePrecision());
            for (var amount : row.amountByPeriod())
                fit(widths, 7 + amount.period(), amount.value(), p.moneyPrecision());
        }
        for (int i = 0; i < p.periodCount(); i++) {
            fit(widths, 8 + i, p.totals().partialAmount().get(i), p.moneyPrecision());
            fit(widths, 8 + i, p.totals().accumulatedAmount().get(i), p.moneyPrecision());
        }
        return widths;
    }

    private static void fit(int[] widths, int column, String value, int precision) {
        if (value != null)
            fit(
                    widths,
                    column,
                    new BigDecimal(value)
                            .setScale(Math.max(0, precision), RoundingMode.HALF_UP)
                            .toPlainString());
    }

    private static void fit(int[] widths, int column, String printed) {
        widths[column] = Math.max(widths[column], printed.length() + 2);
    }

    private static String periodo(Sheet p, int index) {
        return ("SEMANA".equalsIgnoreCase(p.timeUnit()) ? "Semana " : "Mes ") + (index + 1);
    }

    /** Un nombre larguísimo se recorta: su fila queda fija y taparía la pantalla. */
    private static String corto(String value) {
        String single = safe(value).replaceAll("\\s+", " ").strip();
        return single.length() <= LARGO_IDENTIDAD ? single : HojaExcel.cortar(single, LARGO_IDENTIDAD) + "…";
    }

    private static void identity(Row row, String value, int width, CellStyle style) {
        cell(row, 0, value, style);
        row.setHeightInPoints(HojaExcel.alto(value, width));
    }

    /** Las primeras celdas de la fila, con el alto que necesita la más larga. */
    private static void textos(Row row, int[] widths, CellStyle style, String... values) {
        float height = 0;
        for (int i = 0; i < values.length; i++) {
            cell(row, i, values[i], style);
            height = Math.max(height, HojaExcel.alto(values[i], widths[i]));
        }
        row.setHeightInPoints(height);
    }

    private static CellStyle wrapped(Workbook wb, CellStyle base) {
        CellStyle style = wb.createCellStyle();
        style.cloneStyleFrom(base);
        style.setWrapText(true);
        return style;
    }

    private static void cell(Row row, int column, String value, CellStyle style) {
        Cell cell = row.createCell(column);
        cell.setCellValue(value);
        cell.setCellStyle(style);
    }

    private static void number(XSSFRow row, int column, String value, CellStyle style) {
        XSSFCell cell = row.createCell(column);
        cell.setCellStyle(style);
        if (value != null) HojaExcel.numero(cell, new BigDecimal(value));
    }

    private static CellStyle numeric(Workbook wb, CellStyle base, int precision) {
        return numeric(wb, base, precision <= 0 ? "0" : "0." + "0".repeat(precision));
    }

    private static CellStyle numeric(Workbook wb, CellStyle base, String format) {
        CellStyle style = wb.createCellStyle();
        style.cloneStyleFrom(base);
        style.setDataFormat(wb.createDataFormat().getFormat(format));
        return style;
    }

    private static String safe(String value) {
        return value == null ? "" : value;
    }

    private static String sheetName(String code, String name) {
        String base = code == null || code.isBlank() ? name : code;
        if (base == null) base = "";
        return HojaExcel.nombre(base.replaceAll("\\d{6,}", "").replace("..", "_"), "Cronograma");
    }
}
