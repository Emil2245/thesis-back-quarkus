package ec.uce.propuestas.documentos.render;

import ec.uce.propuestas.documentos.contract.DocumentProjectionV1;
import ec.uce.propuestas.documentos.contract.DocumentProjectionV1.*;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Function;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.FillPatternType;
import org.apache.poi.ss.usermodel.HorizontalAlignment;
import org.apache.poi.ss.usermodel.IndexedColors;
import org.apache.poi.ss.usermodel.PrintSetup;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.VerticalAlignment;
import org.apache.poi.ss.util.CellRangeAddress;
import org.apache.poi.xssf.usermodel.XSSFSheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;

/** Serializes Core's ordered, render-ready APU projection without calculating amounts. */
public final class ApuXlsxRenderer {
    private static final int[] ANCHOS = {44, 14, 20, 20, 20, 20};
    /**
     * Puntos de alto que caben en una hoja. La A4 vertical deja 770 entre márgenes y, para que entren los 138
     * caracteres de ancho, se imprime al 74 %: caben 1 040. El resto es holgura.
     */
    private static final float ALTO_HOJA = 1000;
    /** El alto normal de Excel, sin aire: deja sitio para las firmas en la misma hoja. */
    private static final float ALTO_RENGLON = 15;

    private ApuXlsxRenderer() {}

    public static byte[] renderizar(DocumentProjectionV1 projection) {
        if (!"apus".equals(projection.documento())
                || !"xlsx".equals(projection.formato())
                || !projection.opciones().keySet().equals(Set.of("layout"))
                || !Set.of("pestanas", "apilado").contains(projection.opciones().get("layout"))) {
            throw new IllegalArgumentException("Opciones incompatibles con APU XLSX");
        }
        try (var wb = new XSSFWorkbook();
                var out = new ByteArrayOutputStream()) {
            var snapshot = projection.snapshot();
            var styles = new Styles(wb, snapshot);
            boolean stacked = "apilado".equals(projection.opciones().get("layout"));
            XSSFSheet common = stacked && !snapshot.apuRender().isEmpty() ? wb.createSheet("APUs") : null;
            var used = new HashSet<String>();
            int offset = 0;
            for (var apu : snapshot.apuRender()) {
                var sheet = stacked ? common : wb.createSheet(sheetName(apu, used));
                if (stacked && offset > 0) sheet.setRowBreak(offset - 1);
                var cursor = new Cursor(sheet, stacked ? offset : 0, styles, apu);
                block(cursor, snapshot, apu);
                cursor.flush();
                configure(wb, sheet, cursor.index);
                offset = cursor.index;
            }
            HojaExcel.quitarPuntoSuelto(wb);
            wb.write(out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new IllegalStateException("No se pudo generar el XLSX de APUs", e);
        }
    }

    private static void block(Cursor c, Snapshot snapshot, ApuView apu) {
        c.line(FormularioApu.TITULO, c.styles.heading);
        c.line(snapshot.proyecto().direccionInstitucional(), false);
        c.line(snapshot.proyecto().subdireccionInstitucional(), false);
        c.line("PROYECTO: " + snapshot.proyecto().nombre(), true);
        c.line("Año: " + snapshot.proyecto().anio(), false);
        if (apu.nombreProyectoHeader() != null) c.line("Proyecto: " + apu.nombreProyectoHeader(), false);
        c.pair(FormularioApu.RUBRO + apu.descripcion(), FormularioApu.UNIDAD + apu.unidad());
        c.pair(FormularioApu.DETALLE, FormularioApu.CODIGO + apu.etiquetaCodigo());
        for (var section : apu.bloques()) {
            boolean hourly = FormularioApu.porHora(section.tipo());
            c.section(section.etiqueta(), section.tipo());
            for (var projected : section.filas()) {
                var detail = projected.detalle();
                var descriptions = chunks(
                        FormularioApu.descripcion(projected, snapshot.display().precisionPorcentaje()));
                var units = chunks(detail.unidad());
                int count = Math.max(descriptions.size(), hourly ? 0 : units.size());
                for (int i = 0; i < count; i++) {
                    var row = c.nextInTable();
                    String description = i < descriptions.size() ? descriptions.get(i) : "";
                    c.text(row, 0, hourly ? 0 : 1, description, c.styles.cell);
                    if (!hourly) c.text(row, 2, 2, i < units.size() ? units.get(i) : "", c.styles.cell);
                    if (i != 0) continue;
                    if (hourly) {
                        c.number(row, 1, detail.cantidad(), c.styles.effective);
                        c.number(row, 2, detail.precioEfectivo(), c.styles.operand);
                        boolean empty = FormularioApu.sinCostoHora(projected);
                        c.number(row, 3, projected.costoHora(), empty ? c.styles.hiddenZero : c.styles.operand);
                        c.number(row, 4, detail.rendimiento(), c.styles.effective);
                    } else {
                        c.number(row, 3, detail.cantidad(), c.styles.effective);
                        c.number(row, 4, detail.precioEfectivo(), c.styles.operand);
                    }
                    c.number(row, 5, projected.costo(), c.styles.fila);
                }
            }
            if (section.mostrarSubtotal()) {
                c.amount(
                        FormularioApu.subtotal(section.tipo()), c.styles.header, section.subtotal(), c.styles.subtotal);
            }
            c.endSection();
        }
        var footer = apu.pie();
        for (var subtotal : footer.subtotales())
            c.total(FormularioApu.subtotal(subtotal.tipo()), subtotal.valor(), c.styles.subtotal);
        c.total(FormularioApu.COSTO_DIRECTO, footer.costoDirecto(), c.styles.costoDirecto);
        var indirect = c.nextInTable();
        c.text(indirect, 0, 3, FormularioApu.INDIRECTOS, c.styles.headerNumber);
        c.number(indirect, 4, footer.porcentajeIndirecto(), c.styles.percent(footer.porcentajeIndirecto()));
        c.number(indirect, 5, footer.costoIndirecto(), c.styles.costoIndirecto);
        c.total(FormularioApu.COSTO_TOTAL, footer.costoTotal(), c.styles.costoTotal);
        c.total(FormularioApu.VALOR_OFERTADO, footer.valorOfertado(), c.styles.precioUnitario);
        for (String linea : NotaIva.conNota(footer.mensaje())) c.line(linea, false);
        signatures(c, snapshot.firmantes());
    }

    private static void signatures(Cursor c, List<Firmante> signers) {
        Map<String, List<Firmante>> groups = new LinkedHashMap<>();
        groups.put("CONSOLIDADO", new ArrayList<>());
        groups.put("APROBADO", new ArrayList<>());
        signers.stream()
                .sorted(Comparator.comparingInt(Firmante::orden).thenComparing(f -> f.id().toString()))
                .forEach(f -> groups.computeIfAbsent(f.rol(), ignored -> new ArrayList<>())
                        .add(f));
        groups.forEach((role, values) -> {
            for (var signer : values)
                c.together(() -> {
                    if (signer == values.getFirst())
                        c.line(
                                safe(role) + (role.equals("CONSOLIDADO") || role.equals("APROBADO") ? " POR:" : ":"),
                                true);
                    c.signer(safe(signer.nombre()) + "\n" + safe(signer.cargo()));
                });
        });
    }

    private static String sheetName(ApuView apu, Set<String> used) {
        String base = HojaExcel.nombre(apu.codigo(), "APU");
        String name = base;
        int attempt = 0;
        while (!used.add(name.toLowerCase(Locale.ROOT))) {
            String suffix = "-" + apu.id().toString().replace("-", "").substring(0, 8) + "-" + (++attempt);
            name = HojaExcel.cortar(base, 31 - suffix.length()) + suffix;
        }
        return name;
    }

    private static void configure(XSSFWorkbook wb, XSSFSheet sheet, int rows) {
        for (int i = 0; i < ANCHOS.length; i++) sheet.setColumnWidth(i, ANCHOS[i] * 256);
        sheet.getPrintSetup().setPaperSize(PrintSetup.A4_PAPERSIZE);
        sheet.getPrintSetup().setLandscape(false);
        sheet.getPrintSetup().setFitWidth((short) 1);
        sheet.getPrintSetup().setFitHeight((short) 0);
        sheet.setFitToPage(true);
        HojaExcel.numerarPaginas(sheet);
        sheet.setMargin(Sheet.TopMargin, 0.5);
        sheet.setMargin(Sheet.BottomMargin, 0.5);
        sheet.setMargin(Sheet.LeftMargin, 0.4);
        sheet.setMargin(Sheet.RightMargin, 0.4);
        wb.setPrintArea(wb.getSheetIndex(sheet), 0, 5, 0, rows - 1);
    }

    private static String safe(String value) {
        return value == null ? "" : value.replaceAll("[\\p{Cc}&&[^\\n\\t]]", "");
    }

    private static List<String> chunks(String value) {
        String text = safe(value);
        int height = 0;
        for (String line : text.split("\n", -1)) height += Math.max(1, (line.length() + 29) / 30);
        if (text.length() <= 32767 && Math.max(24, height * 15) <= 240) return List.of(text);
        var result = new ArrayList<String>();
        int start = 0;
        while (start < text.length()) {
            int end = start, lines = 1, columns = 0, boundary = start;
            while (end < text.length()) {
                int cp = text.codePointAt(end), nextLines = lines, nextColumns = columns + (cp == '\t' ? 4 : 1);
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
        return result.isEmpty() ? List.of("") : result;
    }

    private static final class Styles {
        // Fuera de la tabla: texto, texto en negrita y título centrado.
        final CellStyle text, title, heading;
        // Dentro, con bordes: texto, título de sección, encabezado de texto y encabezado de números.
        final CellStyle cell, section, header, headerNumber;
        final CellStyle operand, effective, hiddenZero;
        final CellStyle fila, subtotal, costoDirecto, costoIndirecto, costoTotal, precioUnitario;
        // Un estilo por formato distinto: con la regla por defecto, uno solo.
        final Map<String, CellStyle> porFormato = new HashMap<>();
        final XSSFWorkbook wb;
        final int precisionPorcentaje;

        Styles(XSSFWorkbook wb, Snapshot snapshot) {
            this.wb = wb;
            Display display = snapshot.display();
            precisionPorcentaje = display.precisionPorcentaje();
            text = wb.createCellStyle();
            text.setWrapText(true);
            text.setVerticalAlignment(VerticalAlignment.TOP);
            title = wb.createCellStyle();
            title.cloneStyleFrom(text);
            var font = wb.createFont();
            font.setBold(true);
            title.setFont(font);
            heading = wb.createCellStyle();
            heading.cloneStyleFrom(title);
            heading.setAlignment(HorizontalAlignment.CENTER);
            cell = wb.createCellStyle();
            cell.cloneStyleFrom(text);
            cell.setVerticalAlignment(VerticalAlignment.CENTER);
            HojaExcel.bordes(cell);
            header = wb.createCellStyle();
            header.cloneStyleFrom(cell);
            header.setFont(font);
            headerNumber = wb.createCellStyle();
            headerNumber.cloneStyleFrom(header);
            headerNumber.setAlignment(HorizontalAlignment.RIGHT);
            section = wb.createCellStyle();
            section.cloneStyleFrom(header);
            section.setFillForegroundColor(IndexedColors.GREY_25_PERCENT.getIndex());
            section.setFillPattern(FillPatternType.SOLID_FOREGROUND);
            var d = DecimalesApu.de(snapshot.parametros().redondeo(), display.precision());
            Function<Integer, CellStyle> importe = decimales -> numeric(d.formatoExcel(decimales));
            fila = importe.apply(d.fila());
            subtotal = importe.apply(d.subtotal());
            costoDirecto = importe.apply(d.costoDirecto());
            costoIndirecto = importe.apply(d.costoIndirecto());
            costoTotal = importe.apply(d.costoTotal());
            precioUnitario = importe.apply(d.precioUnitario());
            String formato = NumeroImpreso.formatoExcel(display.precision());
            operand = numeric(formato);
            hiddenZero = numeric(formato + ";-" + formato + ";\"\"");
            effective = numeric("0.##############################");
        }

        CellStyle percent(BigDecimal value) {
            return value == null ? cell : numeric(NumeroImpreso.formatoPorcentaje(value, precisionPorcentaje));
        }

        private CellStyle numeric(String format) {
            return porFormato.computeIfAbsent(format, ignored -> {
                var style = wb.createCellStyle();
                style.cloneStyleFrom(cell);
                style.setAlignment(HorizontalAlignment.RIGHT);
                style.setDataFormat(wb.createDataFormat().getFormat(format));
                return style;
            });
        }
    }

    private record Cell(String text, BigDecimal number, CellStyle style) {}

    private static final class Row {
        final Map<Integer, Cell> cells = new TreeMap<>();
        float height = 18;
        /** Primera y última columna de cada celda combinada. */
        final List<int[]> merges = new ArrayList<>();

        boolean table;
    }

    private static final class Cursor {
        final XSSFSheet sheet;
        final Styles styles;
        final List<String> identity;
        int index;
        float pageHeight;
        Row pending;
        /** Filas que no se deben separar, mientras se juntan. */
        List<Row> group;

        List<Row> headings = List.of();
        boolean first;

        Cursor(XSSFSheet sheet, int index, Styles styles, ApuView apu) {
            this.sheet = sheet;
            this.index = index;
            this.styles = styles;
            identity = List.of(
                    "APU código: " + preview(apu.etiquetaCodigo()), "APU descripción: " + preview(apu.descripcion()));
        }

        Row next() {
            flush();
            pending = new Row();
            return pending;
        }

        /** Fila con bordes en las seis columnas. */
        Row nextInTable() {
            var row = next();
            row.table = true;
            return row;
        }

        void flush() {
            if (pending == null) return;
            if (group != null) {
                group.add(pending);
                pending = null;
                return;
            }
            boolean pageBreak = pageHeight + pending.height + (first ? headingHeight() : 0) > ALTO_HOJA;
            if (pageBreak) newPage();
            if (first || pageBreak) headings.forEach(this::write);
            first = false;
            write(pending);
            pending = null;
        }

        void newPage() {
            sheet.setRowBreak(index - 1);
            pageHeight = 0;
            pageHeader();
        }

        /** Las filas que añade {@code content} salen en la misma hoja, salvo que no quepan ni en una entera. */
        void together(Runnable content) {
            flush();
            group = new ArrayList<>();
            content.run();
            flush();
            var rows = group;
            group = null;
            float height = 0;
            for (var row : rows) height += row.height;
            // Una hoja que continúa empieza con el código y la descripción, de un renglón cada uno.
            if (pageHeight + height > ALTO_HOJA && height + 2 * 18 <= ALTO_HOJA) newPage();
            for (var row : rows) {
                pending = row;
                flush();
            }
        }

        /** Nombre y cargo, y al lado el sitio para firmar. */
        void signer(String value) {
            boolean firstChunk = true;
            for (String chunk : chunks(value)) {
                var row = next();
                text(row, 0, 2, chunk, styles.text);
                if (firstChunk) text(row, 3, 5, "FIRMA:", styles.text);
                firstChunk = false;
            }
        }

        float headingHeight() {
            float sum = 0;
            for (var row : headings) sum += row.height;
            return sum;
        }

        void section(String label, SeccionTipo tipo) {
            flush();
            var title = new Row();
            title.table = true;
            text(title, 0, 5, label, styles.section);
            headings = List.of(
                    title, heading(tipo, FormularioApu.columnas(tipo)), heading(tipo, FormularioApu.letras(tipo)));
            first = true;
        }

        private Row heading(SeccionTipo tipo, List<String> values) {
            var row = new Row();
            row.table = true;
            // Sin costo hora sobra una columna: la descripción ocupa las dos primeras.
            int extra = ANCHOS.length - values.size();
            for (int i = 0; i < values.size(); i++) {
                var style = i < FormularioApu.primeraNumerica(tipo) ? styles.header : styles.headerNumber;
                text(row, i == 0 ? 0 : i + extra, i + extra, values.get(i), style);
            }
            row.height = ALTO_RENGLON; // Son rótulos de un renglón.
            return row;
        }

        void endSection() {
            flush();
            if (first) {
                if (pageHeight + headingHeight() > ALTO_HOJA) newPage();
                headings.forEach(this::write);
            }
            headings = List.of();
            first = false;
        }

        /** Solo en las hojas que continúan un APU; la primera ya lleva el encabezado del formulario. */
        void pageHeader() {
            for (String value : identity) {
                var row = new Row();
                text(row, 0, 5, value, styles.title);
                write(row);
            }
        }

        static String preview(String value) {
            String single = value == null ? "" : value.replaceAll("\\s+", " ").strip();
            return single.length() <= 90 ? single : HojaExcel.cortar(single, 89) + "…";
        }

        void write(Row source) {
            if (index >= 1_048_576) throw new IllegalArgumentException("APU excede límite de filas XLSX");
            var row = sheet.createRow(index++);
            row.setHeightInPoints(source.height);
            for (var entry : source.cells.entrySet()) {
                var cell = row.createCell(entry.getKey());
                var value = entry.getValue();
                cell.setCellStyle(value.style());
                if (value.number() == null) cell.setCellValue(value.text());
                else HojaExcel.numero(cell, value.number());
            }
            if (source.table)
                for (int i = 0; i < ANCHOS.length; i++)
                    if (row.getCell(i) == null) row.createCell(i).setCellStyle(styles.cell);
            for (var merge : source.merges)
                sheet.addMergedRegionUnsafe(new CellRangeAddress(row.getRowNum(), row.getRowNum(), merge[0], merge[1]));
            pageHeight += source.height;
        }

        void text(Row row, int from, int to, String value, CellStyle style) {
            row.cells.put(from, new Cell(value, null, style));
            if (to > from) row.merges.add(new int[] {from, to});
            int ancho = ancho(from, to);
            if (style == styles.title) ancho = ancho * 92 / 100; // La negrita ocupa más.
            row.height = Math.max(row.height, Math.min(240, HojaExcel.alto(value, ancho)));
        }

        private static int ancho(int from, int to) {
            int sum = 0;
            for (int i = from; i <= to; i++) sum += ANCHOS[i];
            return sum;
        }

        void number(Row row, int col, BigDecimal value, CellStyle style) {
            if (value != null) row.cells.put(col, new Cell(null, value, style));
        }

        void line(String value, boolean bold) {
            line(value, bold ? styles.title : styles.text);
        }

        void line(String value, CellStyle style) {
            if (value == null || value.isBlank()) return;
            for (String chunk : chunks(value)) text(next(), 0, 5, chunk, style);
        }

        /** Dos datos del encabezado en la misma fila, como en el formulario, o uno por fila si no caben. */
        void pair(String left, String right) {
            if (chunks(left).size() > 1 || right.contains("\n") || right.length() >= ancho(4, 5)) {
                line(left, true);
                line(right, true);
                return;
            }
            var row = next();
            text(row, 0, 3, safe(left), styles.title);
            text(row, 4, 5, safe(right), styles.title);
        }

        void amount(String label, CellStyle labelStyle, BigDecimal value, CellStyle style) {
            var row = nextInTable();
            text(row, 0, 4, label, labelStyle);
            number(row, 5, value, style);
        }

        void total(String label, BigDecimal value, CellStyle style) {
            amount(label, styles.headerNumber, value, style);
        }
    }
}
