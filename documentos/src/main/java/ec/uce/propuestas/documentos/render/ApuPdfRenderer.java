package ec.uce.propuestas.documentos.render;

import ec.uce.propuestas.documentos.contract.DocumentProjectionV1;
import ec.uce.propuestas.documentos.contract.DocumentProjectionV1.*;
import java.awt.Color;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.openpdf.text.Document;
import org.openpdf.text.Element;
import org.openpdf.text.Font;
import org.openpdf.text.Phrase;
import org.openpdf.text.Rectangle;
import org.openpdf.text.pdf.BaseFont;
import org.openpdf.text.pdf.ColumnText;
import org.openpdf.text.pdf.PdfPCell;
import org.openpdf.text.pdf.PdfPTable;
import org.openpdf.text.pdf.PdfPageEventHelper;
import org.openpdf.text.pdf.PdfReader;
import org.openpdf.text.pdf.PdfStamper;
import org.openpdf.text.pdf.PdfWriter;

/** A4 serialization of Core's ordered and reconciled APU presentation, without recalculation. */
public final class ApuPdfRenderer {
    private static final Color GRIS = new Color(220, 220, 220);
    private static volatile BaseFont font;

    private ApuPdfRenderer() {}

    public static byte[] renderizar(DocumentProjectionV1 projection) {
        if (!"apus".equals(projection.documento())
                || !"pdf".equals(projection.formato())
                || !projection.opciones().isEmpty()) {
            throw new IllegalArgumentException("Opciones incompatibles con APU PDF");
        }
        var snapshot = projection.snapshot();
        if (snapshot.apuRender().isEmpty()) throw new IllegalArgumentException("Documento APU vacío");
        var format = new Format(snapshot, loadFont());
        try (var body = new ByteArrayOutputStream();
                var output = new ByteArrayOutputStream()) {
            var doc = new Document(new Rectangle(595, 842), 24, 24, 62, 40);
            var writer = PdfWriter.getInstance(doc, body);
            var header = new Identifier(format.normal);
            writer.setPageEvent(header);
            doc.open();
            boolean first = true;
            for (var apu : snapshot.apuRender()) {
                header.apu = apu;
                // La primera página del documento ya se abrió con doc.open().
                if (!first) {
                    header.continuation = false;
                    doc.newPage();
                }
                first = false;
                block(doc, snapshot, apu, format);
            }
            doc.close();
            var reader = new PdfReader(body.toByteArray());
            try {
                var stamper = new PdfStamper(reader, output);
                int pages = reader.getNumberOfPages();
                for (int page = 1; page <= pages; page++) {
                    ColumnText.showTextAligned(
                            stamper.getOverContent(page),
                            Element.ALIGN_CENTER,
                            new Phrase("Página " + page + " de " + pages, format.normal),
                            297.5f,
                            20,
                            0);
                }
                stamper.close();
            } finally {
                reader.close();
            }
            return output.toByteArray();
        } catch (Exception e) {
            throw new IllegalStateException("No se pudo generar el PDF de APUs", e);
        }
    }

    private static void block(Document doc, Snapshot snapshot, ApuView apu, Format f) throws Exception {
        line(doc, FormularioApu.TITULO, f.bold);
        line(doc, snapshot.proyecto().direccionInstitucional(), f.normal);
        line(doc, snapshot.proyecto().subdireccionInstitucional(), f.normal);
        line(doc, "PROYECTO: " + snapshot.proyecto().nombre(), f.bold);
        line(doc, "Año: " + snapshot.proyecto().anio(), f.normal);
        if (apu.nombreProyectoHeader() != null) line(doc, "Proyecto: " + apu.nombreProyectoHeader(), f.normal);
        pair(doc, FormularioApu.RUBRO + apu.descripcion(), FormularioApu.UNIDAD + apu.unidad(), f);
        pair(doc, FormularioApu.DETALLE, FormularioApu.CODIGO + apu.etiquetaCodigo(), f);
        for (var section : apu.bloques()) {
            boolean hourly = FormularioApu.porHora(section.tipo());
            var table = table(
                    hourly
                            ? new float[] {3.4f, 1, 1.3f, 1.2f, 1.3f, 1.2f}
                            : new float[] {4.4f, 1.3f, 1.2f, 1.3f, 1.2f});
            var title = cell(section.etiqueta(), f.bold, false);
            title.setColspan(table.getNumberOfColumns());
            title.setBackgroundColor(GRIS);
            table.addCell(title);
            int firstNumber = FormularioApu.primeraNumerica(section.tipo());
            for (var labels : List.of(FormularioApu.columnas(section.tipo()), FormularioApu.letras(section.tipo())))
                for (int i = 0; i < labels.size(); i++) table.addCell(cell(labels.get(i), f.bold, i >= firstNumber));
            table.setHeaderRows(3);
            for (var row : section.filas()) {
                var detail = row.detalle();
                var descriptions = chunks(FormularioApu.descripcion(row, f.percent));
                var units = hourly ? List.of("") : chunks(detail.unidad());
                for (int i = 0; i < Math.max(descriptions.size(), units.size()); i++) {
                    table.addCell(cell(i < descriptions.size() ? descriptions.get(i) : "", f.normal, false));
                    if (!hourly) table.addCell(cell(i < units.size() ? units.get(i) : "", f.normal, false));
                    table.addCell(cell(i == 0 ? effective(detail.cantidad()) : "", f.normal, true));
                    table.addCell(cell(
                            i == 0 ? NumeroImpreso.completo(detail.precioEfectivo(), f.money) : "", f.normal, true));
                    if (hourly) {
                        table.addCell(cell(
                                i == 0 && !FormularioApu.sinCostoHora(row)
                                        ? NumeroImpreso.completo(row.costoHora(), f.money)
                                        : "",
                                f.normal,
                                true));
                        table.addCell(cell(i == 0 ? effective(detail.rendimiento()) : "", f.normal, true));
                    }
                    table.addCell(cell(i == 0 ? f.d.texto(row.costo(), f.d.fila()) : "", f.normal, true));
                }
            }
            if (section.filas().isEmpty()) {
                for (int i = 0; i < table.getNumberOfColumns(); i++) table.addCell(cell("", f.normal, false));
            }
            if (section.mostrarSubtotal()) {
                var label = cell(FormularioApu.subtotal(section.tipo()), f.bold, false);
                label.setColspan(table.getNumberOfColumns() - 1);
                table.addCell(label);
                table.addCell(cell(f.d.texto(section.subtotal(), f.d.subtotal()), f.bold, true));
            }
            doc.add(table);
        }
        var footer = apu.pie();
        for (var subtotal : footer.subtotales())
            total(doc, f, FormularioApu.subtotal(subtotal.tipo()), f.d.texto(subtotal.valor(), f.d.subtotal()));
        total(doc, f, FormularioApu.COSTO_DIRECTO, f.d.texto(footer.costoDirecto(), f.d.costoDirecto()));
        total(
                doc,
                f,
                FormularioApu.INDIRECTOS,
                NumeroImpreso.porcentaje(footer.porcentajeIndirecto(), f.percent),
                f.d.texto(footer.costoIndirecto(), f.d.costoIndirecto()));
        total(doc, f, FormularioApu.COSTO_TOTAL, f.d.texto(footer.costoTotal(), f.d.costoTotal()));
        total(doc, f, FormularioApu.VALOR_OFERTADO, f.d.texto(footer.valorOfertado(), f.d.precioUnitario()));
        for (String linea : NotaIva.conNota(footer.mensaje())) line(doc, linea, f.normal);
        signatures(doc, snapshot.firmantes(), f);
    }

    private static void signatures(Document doc, List<Firmante> signers, Format f) throws Exception {
        Map<String, List<Firmante>> groups = new LinkedHashMap<>();
        groups.put("CONSOLIDADO", new ArrayList<>());
        groups.put("APROBADO", new ArrayList<>());
        signers.stream()
                .sorted(Comparator.comparingInt(Firmante::orden).thenComparing(s -> s.id().toString()))
                .forEach(s -> groups.computeIfAbsent(s.rol(), ignored -> new ArrayList<>())
                        .add(s));
        for (var group : groups.entrySet()) {
            if (group.getValue().isEmpty()) continue;
            String role = group.getKey();
            for (var signer : group.getValue()) {
                // Rótulo, nombre, cargo y firma van en una tabla que no se parte entre páginas.
                var table = table(new float[] {5.7f, 3.7f});
                table.setKeepTogether(true);
                if (signer == group.getValue().getFirst())
                    for (String chunk : chunks(
                            safe(role) + (role.equals("CONSOLIDADO") || role.equals("APROBADO") ? " POR:" : ":"),
                            400)) {
                        var label = cell(chunk, f.bold, false);
                        label.setColspan(2);
                        table.addCell(label);
                    }
                String sign = "FIRMA:";
                for (String chunk : chunks(safe(signer.nombre()) + "\n" + safe(signer.cargo()), 240)) {
                    table.addCell(cell(chunk, f.normal, false));
                    table.addCell(cell(sign, f.normal, false));
                    sign = "";
                }
                doc.add(table);
            }
        }
    }

    /** Fila del pie: el rótulo y sus valores, alineados con las últimas columnas de las tablas. */
    private static void total(Document doc, Format f, String... values) throws Exception {
        var table = table(values.length == 2 ? new float[] {8.2f, 1.2f} : new float[] {6.9f, 1.3f, 1.2f});
        for (String value : values) table.addCell(cell(value, f.bold, true));
        doc.add(table);
    }

    /** Dos datos del encabezado en la misma fila, como en el formulario, o uno por fila si no caben. */
    private static void pair(Document doc, String left, String right, Format f) throws Exception {
        if (left.length() > 400 || left.contains("\n") || right.contains("\n") || right.length() > 40) {
            line(doc, left, f.bold);
            line(doc, right, f.bold);
            return;
        }
        var table = table(new float[] {6.7f, 2.7f});
        table.addCell(cell(safe(left), f.bold, false));
        table.addCell(cell(safe(right), f.bold, false));
        doc.add(table);
    }

    private static void line(Document doc, String value, Font font) throws Exception {
        if (value == null || value.isBlank()) return;
        var table = table(new float[] {1});
        // A todo el ancho caben más de 80 caracteres por renglón; el trozo solo limita el alto de la celda.
        for (String chunk : chunks(value, 400)) table.addCell(cell(chunk, font, false));
        doc.add(table);
    }

    private static PdfPTable table(float[] widths) throws Exception {
        var table = new PdfPTable(widths.length);
        table.setWidths(widths);
        table.setWidthPercentage(100);
        table.setSplitRows(false);
        table.setSplitLate(false);
        return table;
    }

    private static PdfPCell cell(String text, Font font, boolean numeric) {
        var cell = new PdfPCell(new Phrase(text, font));
        cell.setPadding(3);
        cell.setPaddingTop(1); // El interlineado ya deja aire arriba.
        cell.setLeading(10, 0);
        cell.setHorizontalAlignment(numeric ? Element.ALIGN_RIGHT : Element.ALIGN_LEFT);
        cell.setVerticalAlignment(Element.ALIGN_TOP);
        return cell;
    }

    private static String safe(String value) {
        return value == null ? "" : value.replaceAll("[\\p{Cc}&&[^\\n\\t]]", "");
    }

    // Limit both width and explicit line breaks so a physical table row always fits a page.
    private static List<String> chunks(String value) {
        return chunks(value, 80);
    }

    private static List<String> chunks(String value, int max) {
        String text = safe(value);
        var result = new ArrayList<String>();
        int start = 0;
        while (start < text.length()) {
            int end = start, count = 0, lines = 0, boundary = start;
            while (end < text.length() && count < max && lines < 10) {
                int cp = text.codePointAt(end);
                end += Character.charCount(cp);
                count++;
                if (cp == '\n') lines++;
                if (Character.isWhitespace(cp)) boundary = end;
            }
            if (end < text.length() && boundary > start) end = boundary;
            result.add(text.substring(start, end));
            start = end;
        }
        return result.isEmpty() ? List.of("") : result;
    }

    private static String effective(BigDecimal value) {
        return value == null ? "" : value.stripTrailingZeros().toPlainString();
    }

    private static final class Format {
        final Font normal, bold;
        final int money, percent;
        final DecimalesApu d;

        Format(Snapshot snapshot, BaseFont base) {
            Display display = snapshot.display();
            normal = new Font(base, 8);
            bold = new Font(base, 8, Font.BOLD);
            money = display.precision();
            d = DecimalesApu.de(snapshot.parametros().redondeo(), money);
            percent = display.precisionPorcentaje();
        }
    }

    private static final class Identifier extends PdfPageEventHelper {
        final Font font;
        ApuView apu;
        boolean continuation;

        Identifier(Font font) {
            this.font = font;
        }

        @Override
        public void onStartPage(PdfWriter writer, Document doc) {
            // La primera página de cada APU ya lleva su código en el encabezado.
            if (!continuation) {
                continuation = true;
                return;
            }
            String code = safe(apu.codigo());
            String label = code.codePointCount(0, code.length()) <= 40 && !code.contains("\n")
                    ? "Código: " + code
                    : "Código extenso (ver encabezado)";
            ColumnText.showTextAligned(
                    writer.getDirectContent(), Element.ALIGN_LEFT, new Phrase(label, font), 24, 804, 0);
        }
    }

    private static BaseFont loadFont() {
        BaseFont cached = font;
        if (cached != null) return cached;
        synchronized (ApuPdfRenderer.class) {
            if (font != null) return font;
            try (var in = ApuPdfRenderer.class.getResourceAsStream("/fonts/LiberationSans-Regular.ttf")) {
                if (in == null) throw new IllegalStateException("No se encontró la fuente embebida");
                font = BaseFont.createFont(
                        "LiberationSans-Regular.ttf",
                        BaseFont.IDENTITY_H,
                        BaseFont.EMBEDDED,
                        true,
                        in.readAllBytes(),
                        null);
                return font;
            } catch (IOException e) {
                throw new IllegalStateException("No se pudo cargar la fuente embebida", e);
            }
        }
    }
}
