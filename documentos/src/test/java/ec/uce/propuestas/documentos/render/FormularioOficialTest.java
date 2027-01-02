package ec.uce.propuestas.documentos.render;

import static ec.uce.propuestas.documentos.render.ApuFixtures.copy;
import static ec.uce.propuestas.documentos.render.ApuFixtures.pdf;
import static ec.uce.propuestas.documentos.render.ApuFixtures.xlsx;
import static ec.uce.propuestas.documentos.render.Projections.load;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import ec.uce.propuestas.documentos.contract.DocumentProjectionV1;
import ec.uce.propuestas.documentos.contract.DocumentProjectionV1.ApuBlock;
import ec.uce.propuestas.documentos.contract.DocumentProjectionV1.ApuRow;
import ec.uce.propuestas.documentos.contract.DocumentProjectionV1.Detalle;
import ec.uce.propuestas.documentos.contract.DocumentProjectionV1.SeccionTipo;
import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;
import java.util.stream.IntStream;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.poi.ss.usermodel.BorderStyle;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.HorizontalAlignment;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFCell;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;

/** El APU y el presupuesto llevan los rótulos y la forma de las tablas del formulario oficial. */
class FormularioOficialTest {
    private static final String DESCRIPCION = "Excavación manual en suelo sin clasificar";

    /** Un APU con cuentas exactas: 2 × 3 = 6 y 6 × 0.5 = 3; 2 × 3 = 6. La herramienta menor, con costo hora 0. */
    private static DocumentProjectionV1 documento() {
        var base = load("apus-identidad-pestanas");
        var a = base.snapshot().apuRender().getFirst();
        var bloques = new ArrayList<ApuBlock>();
        for (var tipo : SeccionTipo.values()) {
            boolean porHora = tipo == SeccionTipo.EQUIPO || tipo == SeccionTipo.MANO_OBRA;
            var filas = new ArrayList<ApuRow>();
            if (tipo == SeccionTipo.EQUIPO)
                filas.add(new ApuRow(
                        detalle(tipo, true, "1", "1", "0.15", "0"),
                        "Herramienta Menor",
                        new BigDecimal("0.05"),
                        new BigDecimal("0.15"),
                        new BigDecimal("0")));
            filas.add(ApuFixtures.row(
                    detalle(tipo, false, "2", porHora ? "0.5" : null, porHora ? "3.00" : "6.00", porHora ? "6" : null),
                    "Insumo " + tipo));
            bloques.add(
                    new ApuBlock(tipo, "BLOQUE " + tipo, (short) tipo.ordinal(), filas, new BigDecimal("3.15"), true));
        }
        return ApuFixtures.apus(base, List.of(copy(a, "501-A", DESCRIPCION, bloques, a.pie())));
    }

    private static Detalle detalle(
            SeccionTipo tipo, boolean menor, String cantidad, String rendimiento, String costo, String costoHora) {
        return new Detalle(
                Projections.id(tipo.ordinal() + (menor ? 50 : 10)),
                (short) 1,
                menor,
                "Insumo " + tipo,
                "kg",
                new BigDecimal(cantidad),
                rendimiento == null ? null : new BigDecimal(rendimiento),
                null,
                null,
                new BigDecimal("3"),
                costoHora == null ? null : new BigDecimal(costoHora),
                new BigDecimal(costo),
                null);
    }

    private static List<String> textos(Row fila) {
        var formato = new DataFormatter(Locale.US);
        return IntStream.range(0, 6)
                .mapToObj(c -> formato.formatCellValue(fila.getCell(c)))
                .toList();
    }

    private static List<List<String>> textos(Sheet hoja) {
        var filas = new ArrayList<List<String>>();
        for (var fila : hoja) filas.add(textos(fila));
        return filas;
    }

    private static XSSFWorkbook excel() throws Exception {
        return new XSSFWorkbook(new ByteArrayInputStream(ApuXlsxRenderer.renderizar(xlsx(documento(), "pestanas"))));
    }

    private static String textoPdf(byte[] bytes) throws Exception {
        try (var pdf = Loader.loadPDF(bytes)) {
            return new PDFTextStripper().getText(pdf);
        }
    }

    private static int veces(String texto, String buscado) {
        return texto.split(Pattern.quote(buscado), -1).length - 1;
    }

    @Test
    void elExcelDelApuSigueElFormularioFilaPorFila() throws Exception {
        try (var wb = excel()) {
            var filas = textos(wb.getSheetAt(0));
            int rubro = filas.indexOf(List.of("Rubro: " + DESCRIPCION, "", "", "", "Unidad: m2", ""));
            assertTrue(rubro > 0, filas.toString());
            var esperado = List.of(
                    List.of("Detalle:", "", "", "", "Código: 501-A", ""),
                    List.of("BLOQUE EQUIPO", "", "", "", "", ""),
                    List.of("Descripción", "Cantidad", "Tarifa", "Costo hora", "Rendimiento", "Costo"),
                    List.of("", "A", "B", "C=A*B", "R", "D=C*R"),
                    // Sin costo hora: su costo es un porcentaje de la mano de obra.
                    List.of("Herramienta Menor 5 % MO", "1", "3.00", "", "1", "0.15"),
                    List.of("Insumo EQUIPO", "2", "3.00", "6.00", "0.5", "3.00"),
                    List.of("SUBTOTAL M", "", "", "", "", "3.15"),
                    List.of("BLOQUE MANO_OBRA", "", "", "", "", ""),
                    List.of("Descripción", "Cantidad", "Jornal/hr", "Costo hora", "Rendimiento", "Costo"),
                    List.of("", "A", "B", "C=A*B", "R", "D=C*R"),
                    List.of("Insumo MANO_OBRA", "2", "3.00", "6.00", "0.5", "3.00"),
                    List.of("SUBTOTAL N", "", "", "", "", "3.15"),
                    List.of("BLOQUE MATERIAL", "", "", "", "", ""),
                    List.of("Descripción", "", "Unidad", "Cantidad", "Precio unitario", "Costo"),
                    List.of("", "", "", "A", "B", "C=A*B"),
                    List.of("Insumo MATERIAL", "", "kg", "2", "3.00", "6.00"),
                    List.of("SUBTOTAL O", "", "", "", "", "3.15"),
                    List.of("BLOQUE TRANSPORTE", "", "", "", "", ""),
                    List.of("Descripción", "", "Unidad", "Cantidad", "Tarifa", "Costo"),
                    List.of("", "", "", "A", "B", "C=A*B"),
                    List.of("Insumo TRANSPORTE", "", "kg", "2", "3.00", "6.00"),
                    List.of("SUBTOTAL P", "", "", "", "", "3.15"),
                    List.of("SUBTOTAL M", "", "", "", "", "5.24"),
                    List.of("SUBTOTAL N", "", "", "", "", "5.80"),
                    List.of("SUBTOTAL O", "", "", "", "", "4.32"),
                    List.of("SUBTOTAL P", "", "", "", "", "1.00"),
                    List.of("TOTAL COSTO DIRECTO (M+N+O+P)", "", "", "", "", "16.36"),
                    List.of("INDIRECTOS Y UTILIDAD %", "", "", "", "18 %", "2.94"),
                    List.of("COSTO TOTAL DEL RUBRO", "", "", "", "", "19.30"),
                    List.of("VALOR OFERTADO", "", "", "", "", "19.30"),
                    List.of("ESTE PRECIO NO INCLUYE IVA.", "", "", "", "", ""));
            assertEquals(esperado, filas.subList(rubro + 1, rubro + 1 + esperado.size()));
        }
    }

    /** El hueco junto a la descripción de materiales y transporte no es una columna vacía: es la misma celda. */
    @Test
    void enMaterialesYTransporteLaDescripcionOcupaDosColumnas() throws Exception {
        try (var wb = excel()) {
            var hoja = wb.getSheetAt(0);
            for (var fila : hoja) {
                String rotulo = fila.getCell(0).getStringCellValue();
                if (!rotulo.equals("Insumo MATERIAL") && !rotulo.equals("Insumo TRANSPORTE")) continue;
                assertTrue(hoja.getMergedRegions().stream()
                        .anyMatch(r -> r.formatAsString().equals("A%1$d:B%1$d".formatted(fila.getRowNum() + 1))));
            }
        }
    }

    /** El 0 sigue guardado como número: solo se deja de ver. */
    @Test
    void elCostoHoraDeLaHerramientaMenorNoSeVePeroSigueGuardado() throws Exception {
        try (var wb = excel()) {
            boolean vista = false;
            for (var fila : wb.getSheetAt(0)) {
                if (!fila.getCell(0).getStringCellValue().startsWith("Herramienta Menor")) continue;
                var celda = (XSSFCell) fila.getCell(3);
                assertEquals(CellType.NUMERIC, celda.getCellType());
                assertEquals("0", celda.getRawValue());
                assertEquals("", new DataFormatter(Locale.US).formatCellValue(celda));
                vista = true;
            }
            assertTrue(vista);
        }
        String pdf = textoPdf(ApuPdfRenderer.renderizar(pdf(documento())));
        assertTrue(pdf.contains("Herramienta Menor 5 % MO 1 3.00 1 0.15"), pdf);
    }

    @Test
    void lasTablasDelApuLlevanBordesYLosEncabezadosSeAlineanConSusNumeros() throws Exception {
        try (var wb = excel()) {
            var hoja = wb.getSheetAt(0);
            boolean tabla = false;
            int filas = 0;
            for (var fila : hoja) {
                String rotulo = fila.getCell(0).getStringCellValue();
                if (rotulo.startsWith("BLOQUE ")) tabla = true;
                if (rotulo.startsWith("ESTE PRECIO")) break;
                if (!tabla) continue;
                filas++;
                conBordes(fila, 6);
                if (rotulo.equals("Descripción"))
                    for (int c = 1; c < 6; c++) {
                        String columna = fila.getCell(c).getStringCellValue();
                        if (columna.isEmpty() || columna.equals("Unidad")) continue;
                        assertEquals(
                                HorizontalAlignment.RIGHT,
                                fila.getCell(c).getCellStyle().getAlignment(),
                                columna);
                    }
            }
            assertTrue(filas > 25, "filas " + filas);
        }
    }

    private static void conBordes(Row fila, int columnas) {
        for (int c = 0; c < columnas; c++) {
            assertNotNull(fila.getCell(c), "fila " + fila.getRowNum() + " columna " + c);
            var estilo = fila.getCell(c).getCellStyle();
            for (var borde : List.of(
                    estilo.getBorderTop(), estilo.getBorderBottom(), estilo.getBorderLeft(), estilo.getBorderRight()))
                assertEquals(BorderStyle.THIN, borde, "fila " + fila.getRowNum() + " columna " + c);
        }
    }

    @Test
    void codigoYDescripcionSalenUnaVezPorHoja() throws Exception {
        try (var wb = excel()) {
            String hoja = textos(wb.getSheetAt(0)).toString();
            assertEquals(1, veces(hoja, "501-A"), hoja);
            assertEquals(1, veces(hoja, DESCRIPCION), hoja);
        }
        String pdf = textoPdf(ApuPdfRenderer.renderizar(pdf(documento())));
        assertEquals(1, veces(pdf, "501-A"), pdf);
        assertEquals(1, veces(pdf, DESCRIPCION), pdf);
    }

    @Test
    void elPdfDelApuLlevaLosMismosRotulosYEnElMismoOrden() throws Exception {
        String texto = textoPdf(ApuPdfRenderer.renderizar(pdf(documento())));
        int desde = 0;
        for (String esperado : List.of(
                "Rubro: " + DESCRIPCION,
                "Unidad: m2",
                "Detalle:",
                "Código: 501-A",
                "Descripción Cantidad Tarifa Costo hora Rendimiento Costo",
                "A B C=A*B R D=C*R",
                "Insumo EQUIPO 2 3.00 6.00 0.5 3.00",
                "SUBTOTAL M 3.15",
                "Descripción Cantidad Jornal/hr Costo hora Rendimiento Costo",
                "A B C=A*B R D=C*R",
                "SUBTOTAL N 3.15",
                "Descripción Unidad Cantidad Precio unitario Costo",
                "A B C=A*B",
                "Insumo MATERIAL kg 2 3.00 6.00",
                "SUBTOTAL O 3.15",
                "Descripción Unidad Cantidad Tarifa Costo",
                "A B C=A*B",
                "SUBTOTAL P 3.15",
                "TOTAL COSTO DIRECTO (M+N+O+P) 16.36",
                "INDIRECTOS Y UTILIDAD % 18 % 2.94",
                "COSTO TOTAL DEL RUBRO 19.30",
                "VALOR OFERTADO 19.30",
                "ESTE PRECIO NO INCLUYE IVA.")) {
            int donde = texto.indexOf(esperado, desde);
            assertTrue(donde >= 0, "falta o está fuera de orden: " + esperado + "\n" + texto);
            desde = donde + esperado.length();
        }
    }

    @Test
    void elPresupuestoLlevaBordesEncabezadosAlineadosYElPrecioTotalDeLaOferta() throws Exception {
        var proyeccion = load("presupuesto-firmantes-xlsx");
        try (var wb = new XSSFWorkbook(new ByteArrayInputStream(PresupuestoXlsxRenderer.renderizar(proyeccion)))) {
            boolean tabla = false;
            int filas = 0;
            for (var fila : wb.getSheetAt(0)) {
                String rotulo = fila.getCell(0).getStringCellValue();
                if (rotulo.equals("Ítem")) {
                    tabla = true;
                    for (int c = 4; c < 8; c++)
                        assertEquals(
                                HorizontalAlignment.RIGHT,
                                fila.getCell(c).getCellStyle().getAlignment());
                }
                if (!tabla) continue;
                conBordes(fila, 8);
                filas++;
                if (!rotulo.equals("TOTAL")) continue;
                var oferta = wb.getSheetAt(0).getRow(fila.getRowNum() + 1).getCell(0);
                assertEquals(
                        "PRECIO TOTAL DE LA OFERTA: 4321.99, sin IVA (CUATRO MIL TRESCIENTOS VEINTIUNO CON 99/100 "
                                + "DÓLARES DE LOS ESTADOS UNIDOS DE AMÉRICA)",
                        oferta.getStringCellValue());
                break;
            }
            assertTrue(filas > 3, "filas " + filas);
        }
        String pdf = textoPdf(PresupuestoPdfRenderer.renderizar(load("presupuesto-firmantes-pdf")));
        assertEquals(1, veces(pdf, "PRECIO TOTAL DE LA OFERTA: 4321.99, sin IVA"), pdf);
        assertFalse(pdf.contains("Nota: los precios no incluyen IVA"), pdf);
    }

    @Test
    void losExcelDeApuYPresupuestoNumeranSusPaginasComoElCronograma() throws Exception {
        for (byte[] excel : List.of(
                ApuXlsxRenderer.renderizar(load("apus-identidad-pestanas")),
                ApuXlsxRenderer.renderizar(xlsx(load("apus-identidad-pestanas"), "apilado")),
                PresupuestoXlsxRenderer.renderizar(load("presupuesto-firmantes-xlsx"))))
            try (var wb = new XSSFWorkbook(new ByteArrayInputStream(excel))) {
                for (var hoja : wb)
                    assertEquals("Página &P de &N", hoja.getFooter().getCenter(), hoja.getSheetName());
            }
    }
}
