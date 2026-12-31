package ec.uce.propuestas.documentos.render;

import static ec.uce.propuestas.documentos.render.ApuFixtures.xlsx;
import static ec.uce.propuestas.documentos.render.Projections.id;
import static ec.uce.propuestas.documentos.render.Projections.load;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import ec.uce.propuestas.documentos.contract.DocumentProjectionV1;
import ec.uce.propuestas.documentos.contract.DocumentProjectionV1.ApuBlock;
import ec.uce.propuestas.documentos.contract.DocumentProjectionV1.Capitulo;
import ec.uce.propuestas.documentos.contract.DocumentProjectionV1.Snapshot;
import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipInputStream;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;

/** Un texto que empieza como una fórmula sale tal cual y como texto en los tres Excel. */
class TextoComoFormulaTest {
    private static final List<String> TEXTOS =
            List.of("=HYPERLINK(\"http://evil\",\"Click\")", "- Excavación manual", "+1", "@SUM(A1)");

    @Test
    void enLosApu() throws Exception {
        var base = load("apus-hostil-pestanas");
        var apu = base.snapshot().apuRender().getFirst();
        var bloque = apu.bloques().getFirst();
        for (String texto : TEXTOS) {
            // La descripción del APU sale detrás de «Rubro:»; la de una fila, sola.
            var fila = ApuFixtures.row(bloque.filas().getFirst().detalle(), texto);
            var bloques = List.of(new ApuBlock(
                    bloque.tipo(), bloque.etiqueta(), bloque.ordenCapturado(), List.of(fila), bloque.subtotal(), true));
            for (String layout : List.of("pestanas", "apilado"))
                comprobar(
                        ApuXlsxRenderer.renderizar(xlsx(
                                ApuFixtures.apus(
                                        base, List.of(ApuFixtures.copy(apu, "A-1", texto, bloques, apu.pie()))),
                                layout)),
                        texto);
        }
    }

    @Test
    void enElPresupuesto() throws Exception {
        var base = load("presupuesto-p2-xlsx");
        for (String texto : TEXTOS) {
            var capitulo = new Capitulo(id(1), "1", texto, (short) 1, BigDecimal.ONE, List.of(), List.of());
            comprobar(PresupuestoXlsxRenderer.renderizar(con(base, capitulo)), texto);
        }
    }

    @Test
    void enElCronograma() throws Exception {
        for (String texto : TEXTOS) {
            var fila = CronogramaFixtures.row(
                    "1",
                    "R1",
                    texto,
                    "u",
                    "1",
                    "1",
                    "1",
                    "100",
                    CronogramaFixtures.percentages((String) null),
                    Map.of());
            var hoja = CronogramaFixtures.sheet("P", "Proyecto", 1, List.of(fila));
            comprobar(CronogramaXlsxRenderer.renderizar(CronogramaFixtures.xlsx(hoja)), texto);
        }
    }

    private static void comprobar(byte[] excel, String texto) throws Exception {
        int veces = 0;
        try (var wb = new XSSFWorkbook(new ByteArrayInputStream(excel))) {
            for (var hoja : wb)
                for (var fila : hoja)
                    for (var celda : fila)
                        if (celda.getCellType() == CellType.STRING
                                && celda.getStringCellValue().contains(texto)) {
                            assertFalse(celda.getStringCellValue().contains("'"), celda.getStringCellValue());
                            if (celda.getStringCellValue().equals(texto)) veces++;
                        }
        }
        assertEquals(1, veces, texto);
        try (var zip = new ZipInputStream(new ByteArrayInputStream(excel))) {
            int hojas = 0;
            for (var entrada = zip.getNextEntry(); entrada != null; entrada = zip.getNextEntry()) {
                if (!entrada.getName().startsWith("xl/worksheets/")) continue;
                hojas++;
                String xml = new String(zip.readAllBytes(), StandardCharsets.UTF_8);
                assertFalse(xml.contains("<f>") || xml.contains("<f "), "hay una fórmula en " + entrada.getName());
            }
            assertTrue(hojas > 0);
        }
    }

    private static DocumentProjectionV1 con(DocumentProjectionV1 base, Capitulo capitulo) {
        Snapshot s = base.snapshot();
        return new DocumentProjectionV1(
                base.schemaVersion(),
                base.documento(),
                base.formato(),
                base.opciones(),
                new Snapshot(
                        s.presupuestoId(),
                        s.version(),
                        s.vigente(),
                        s.notas(),
                        s.total(),
                        s.proyecto(),
                        s.parametros(),
                        s.display(),
                        s.firmantes(),
                        List.of(capitulo),
                        s.apus(),
                        s.apuRender()));
    }
}
