package ec.uce.propuestas.documentos.render;

import ec.uce.propuestas.documentos.contract.SpecificationProjectionV1;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import org.apache.poi.xwpf.usermodel.ParagraphAlignment;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFRun;

/** Pure DOCX serialization of Core's ordered, validated technical projection. */
public final class SpecificationsDocxRenderer {
    // En veinteavos de punto: A4, 2.5 cm de margen y 1.25 cm hasta el encabezado y el pie.
    private static final int A4_WIDTH = 11906;
    private static final int A4_HEIGHT = 16838;
    private static final int MARGIN = 1417;
    private static final int HEADER_MARGIN = 708;

    private SpecificationsDocxRenderer() {}

    public static byte[] renderizar(SpecificationProjectionV1 projection) {
        if (projection == null || projection.schemaVersion() != SpecificationProjectionV1.VERSION)
            throw new IllegalArgumentException("Unsupported technical specification version");
        try (var doc = new XWPFDocument();
                var output = new ByteArrayOutputStream()) {
            var title = doc.createParagraph();
            title.setAlignment(ParagraphAlignment.CENTER);
            boldCentered(title, projection.titulo1(), 18);
            var subtitle = doc.createParagraph();
            subtitle.setAlignment(ParagraphAlignment.CENTER);
            boldCentered(subtitle, projection.titulo2(), 16);
            var projectParagraph = doc.createParagraph();
            projectParagraph.setAlignment(ParagraphAlignment.CENTER);
            var project = projectParagraph.createRun();
            project.setFontSize(10);
            project.setText(valid("Proyecto: " + projection.nombreProyecto() + " · Año: " + projection.anio()
                    + " · Fecha de exportación: " + projection.fechaExportacion()));
            doc.createParagraph();
            int index = 1;
            for (var specification : projection.especificaciones()) {
                var header = doc.createParagraph().createRun();
                header.setBold(true);
                header.setFontSize(13);
                header.setText(valid(index++ + ". " + specification.codigo() + " — " + specification.descripcion()
                        + " [" + specification.unidad() + "]"));
                for (String line : lines(specification.especificacionTecnica())) {
                    var body = doc.createParagraph().createRun();
                    body.setFontSize(11);
                    body.setText(valid(line));
                }
            }
            doc.createParagraph();
            var footer = doc.createParagraph().createRun();
            footer.setFontSize(9);
            footer.setItalic(true);
            footer.setText("Generado por Sistema APU · " + projection.fechaExportacion());
            a4(doc);
            doc.write(output);
            return output.toByteArray();
        } catch (IOException e) {
            throw new IllegalStateException("No se pudo generar el documento de Especificaciones Técnicas", e);
        }
    }

    private static void boldCentered(XWPFParagraph paragraph, String value, int size) {
        XWPFRun run = paragraph.createRun();
        run.setBold(true);
        run.setFontSize(size);
        run.setText(valid(value));
    }

    /** Una por párrafo: Word muestra como un espacio el salto de línea que va dentro del texto. */
    private static String[] lines(String text) {
        return text == null ? new String[] {""} : text.split("\\R", -1);
    }

    /** Sin los caracteres que XML no admite ni los de control. */
    private static String valid(String text) {
        return text == null ? "" : text.replaceAll("[\\p{Cc}\\p{Cs}\\uFFFE\\uFFFF&&[^\\t\\r\\n]]", "");
    }

    private static void a4(XWPFDocument doc) {
        var section = doc.getDocument().getBody().addNewSectPr();
        var size = section.addNewPgSz();
        size.setW(A4_WIDTH);
        size.setH(A4_HEIGHT);
        var margins = section.addNewPgMar();
        margins.setTop(MARGIN);
        margins.setBottom(MARGIN);
        margins.setLeft(MARGIN);
        margins.setRight(MARGIN);
        margins.setHeader(HEADER_MARGIN);
        margins.setFooter(HEADER_MARGIN);
        margins.setGutter(0);
    }
}
