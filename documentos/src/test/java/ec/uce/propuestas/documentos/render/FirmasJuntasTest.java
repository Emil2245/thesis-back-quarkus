package ec.uce.propuestas.documentos.render;

import static ec.uce.propuestas.documentos.render.ApuFixtures.pdf;
import static ec.uce.propuestas.documentos.render.ApuFixtures.xlsx;
import static ec.uce.propuestas.documentos.render.Projections.id;
import static ec.uce.propuestas.documentos.render.Projections.load;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import ec.uce.propuestas.documentos.contract.DocumentProjectionV1;
import ec.uce.propuestas.documentos.contract.DocumentProjectionV1.ApuBlock;
import ec.uce.propuestas.documentos.contract.DocumentProjectionV1.ApuRow;
import ec.uce.propuestas.documentos.contract.DocumentProjectionV1.Capitulo;
import ec.uce.propuestas.documentos.contract.DocumentProjectionV1.Firmante;
import ec.uce.propuestas.documentos.contract.DocumentProjectionV1.Rubro;
import ec.uce.propuestas.documentos.contract.DocumentProjectionV1.Snapshot;
import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.stream.IntStream;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;

/** El rótulo, el nombre, el cargo y la firma de cada firmante salen en la misma hoja, caiga donde caiga el salto. */
class FirmasJuntasTest {
    private static final List<Firmante> FIRMANTES = List.of(
            new Firmante(id(1), "NOMBRE1", "CARGO1", "CONSOLIDADO", (short) 1),
            new Firmante(id(2), "NOMBRE2", "CARGO2", "APROBADO", (short) 2),
            new Firmante(id(3), "NOMBRE3", "CARGO3", "APROBADO", (short) 3));

    private static DocumentProjectionV1 apu(int filas) {
        var base = load("apus-identidad-pestanas");
        var a = base.snapshot().apuRender().getFirst();
        var b = a.bloques().getFirst();
        var rows = new ArrayList<ApuRow>();
        for (int i = 0; i < filas; i++)
            rows.add(ApuFixtures.row(b.filas().getFirst().detalle(), "Fila " + i));
        var bloque = new ApuBlock(b.tipo(), b.etiqueta(), b.ordenCapturado(), rows, b.subtotal(), true);
        return ApuFixtures.with(
                base, null, null, FIRMANTES, List.of(ApuFixtures.copy(a, "A", "Obra", List.of(bloque), a.pie())));
    }

    /** Los datos de cada firmante están en la misma hoja, y la hoja del primero de un rol lleva su rótulo. */
    private static void juntas(List<String> hojas, String contexto) {
        assertEquals(
                3,
                hojas.stream().mapToInt(h -> h.split("FIRMA:", -1).length - 1).sum(),
                contexto);
        for (String hoja : hojas) {
            int nombres = 0;
            for (int n = 1; n <= 3; n++) {
                assertEquals(hoja.contains("NOMBRE" + n), hoja.contains("CARGO" + n), contexto + "\n" + hoja);
                if (hoja.contains("NOMBRE" + n)) nombres++;
            }
            assertEquals(nombres, hoja.split("FIRMA:", -1).length - 1, contexto + "\n" + hoja);
            assertEquals(hoja.contains("NOMBRE1"), hoja.contains("CONSOLIDADO POR:"), contexto + "\n" + hoja);
            assertEquals(hoja.contains("NOMBRE2"), hoja.contains("APROBADO POR:"), contexto + "\n" + hoja);
        }
    }

    private static List<String> hojasPdf(byte[] bytes) throws Exception {
        var hojas = new ArrayList<String>();
        try (var pdf = Loader.loadPDF(bytes)) {
            for (int p = 1; p <= pdf.getNumberOfPages(); p++) {
                var texto = new PDFTextStripper();
                texto.setStartPage(p);
                texto.setEndPage(p);
                hojas.add(texto.getText(pdf));
            }
        }
        return hojas;
    }

    @Test
    void enElExcelDeApu() throws Exception {
        int partidos = 0;
        for (int filas = 25; filas < 50; filas++)
            for (String layout : List.of("pestanas", "apilado"))
                try (var wb = new XSSFWorkbook(
                        new ByteArrayInputStream(ApuXlsxRenderer.renderizar(xlsx(apu(filas), layout))))) {
                    var sheet = wb.getSheetAt(0);
                    var saltos = Arrays.stream(sheet.getRowBreaks()).boxed().toList();
                    var hojas = new ArrayList<String>();
                    var hoja = new StringBuilder();
                    for (var row : sheet) {
                        for (var cell : row)
                            if (cell.getCellType() == CellType.STRING)
                                hoja.append(cell.getStringCellValue()).append('\n');
                        if (!saltos.contains(row.getRowNum())) continue;
                        hojas.add(hoja.toString());
                        hoja.setLength(0);
                    }
                    hojas.add(hoja.toString());
                    juntas(hojas, filas + " filas, " + layout);
                    if (hojas.getLast().contains("NOMBRE3") && !hojas.getLast().contains("VALOR OFERTADO")) partidos++;
                }
        assertTrue(partidos > 0, "algún caso tiene el salto entre las firmas");
    }

    @Test
    void enElPdfDeApu() throws Exception {
        int partidos = 0;
        for (int filas = 15; filas < 45; filas++) {
            var hojas = hojasPdf(ApuPdfRenderer.renderizar(pdf(apu(filas))));
            juntas(hojas, filas + " filas");
            if (hojas.size() > 1 && !hojas.getLast().contains("VALOR OFERTADO")) partidos++;
        }
        assertTrue(partidos > 0, "algún caso tiene el salto entre las firmas");
    }

    @Test
    void enElPdfDelPresupuesto() throws Exception {
        var base = load("presupuesto-p2-pdf-vertical");
        var s = base.snapshot();
        int partidos = 0;
        for (int filas = 25; filas < 45; filas++) {
            var rubros = IntStream.range(0, filas)
                    .mapToObj(i -> new Rubro(
                            id(100 + i),
                            id(200 + i),
                            "1." + (i + 1),
                            "C" + i,
                            "Rubro",
                            "u",
                            BigDecimal.ONE,
                            BigDecimal.ONE,
                            BigDecimal.ONE))
                    .toList();
            var capitulo = new Capitulo(id(9), "1", "Obra", (short) 1, BigDecimal.TEN, List.of(), rubros);
            var hojas = hojasPdf(PresupuestoPdfRenderer.renderizar(new DocumentProjectionV1(
                    base.schemaVersion(),
                    base.documento(),
                    base.formato(),
                    base.opciones(),
                    new Snapshot(
                            s.presupuestoId(),
                            s.version(),
                            s.vigente(),
                            null,
                            s.total(),
                            s.proyecto(),
                            s.parametros(),
                            s.display(),
                            FIRMANTES,
                            List.of(capitulo),
                            s.apus(),
                            s.apuRender()))));
            juntas(hojas, filas + " rubros");
            if (hojas.size() > 1 && !hojas.getLast().contains("OFERTA")) partidos++;
        }
        assertTrue(partidos > 0, "algún caso tiene el salto entre las firmas");
    }
}
