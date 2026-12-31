package ec.uce.propuestas.documentos.render;

import static ec.uce.propuestas.documentos.render.ApuFixtures.pdf;
import static ec.uce.propuestas.documentos.render.ApuFixtures.xlsx;
import static ec.uce.propuestas.documentos.render.Projections.load;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import ec.uce.propuestas.documentos.contract.CronogramaProjectionV1.Sheet;
import ec.uce.propuestas.documentos.contract.CronogramaProjectionV1.SheetRow;
import ec.uce.propuestas.documentos.contract.DocumentProjectionV1;
import ec.uce.propuestas.documentos.contract.DocumentProjectionV1.Capitulo;
import ec.uce.propuestas.documentos.contract.DocumentProjectionV1.Parametros;
import ec.uce.propuestas.documentos.contract.DocumentProjectionV1.Redondeo;
import ec.uce.propuestas.documentos.contract.DocumentProjectionV1.Rubro;
import ec.uce.propuestas.documentos.contract.DocumentProjectionV1.Snapshot;
import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;

/** Decimales impresos según la regla de redondeo del proyecto (plan 048). */
class RedondeoDocumentosTest {

    private static final Redondeo POR_DEFECTO = new Redondeo(null, 2, null, null, 2, 2, null);
    private static final Redondeo PRECIO_A_5 = new Redondeo(null, 2, null, null, null, 5, null);
    private static final Redondeo ESCALONADO = new Redondeo(null, null, 4, 3, 3, 2, null);

    @Test
    void con_la_regla_por_defecto_los_documentos_salen_igual_que_sin_regla() throws Exception {
        for (String fixture : List.of("apus-activos-pdf", "apus-inactivos-pdf")) {
            var sinRegla = load(fixture);
            var conRegla = con(sinRegla, POR_DEFECTO, sinRegla.snapshot().capitulos());
            assertEquals(
                    textoPdf(ApuPdfRenderer.renderizar(pdf(sinRegla))),
                    textoPdf(ApuPdfRenderer.renderizar(pdf(conRegla))));
            for (String layout : List.of("pestanas", "apilado")) {
                assertEquals(
                        celdas(ApuXlsxRenderer.renderizar(xlsx(sinRegla, layout))),
                        celdas(ApuXlsxRenderer.renderizar(xlsx(conRegla, layout))));
            }
        }
        for (String p : List.of("p2", "p4")) {
            var excel = load("presupuesto-" + p + "-xlsx");
            assertEquals(
                    celdas(PresupuestoXlsxRenderer.renderizar(excel)),
                    celdas(PresupuestoXlsxRenderer.renderizar(
                            con(excel, POR_DEFECTO, excel.snapshot().capitulos()))));
            var pdf = load("presupuesto-" + p + "-pdf-vertical");
            assertEquals(
                    textoPdf(PresupuestoPdfRenderer.renderizar(pdf)),
                    textoPdf(PresupuestoPdfRenderer.renderizar(
                            con(pdf, POR_DEFECTO, pdf.snapshot().capitulos()))));
        }
    }

    @Test
    void cada_importe_del_apu_lleva_los_decimales_de_su_paso() {
        var d = DecimalesApu.de(ESCALONADO, 2);
        assertEquals("4.394016", d.texto(new BigDecimal("4.394016"), d.fila())); // sin redondear: todos
        assertEquals("4.4978", d.texto(new BigDecimal("4.497800"), d.subtotal()));
        assertEquals("21.756", d.texto(new BigDecimal("21.756000"), d.costoDirecto()));
        assertEquals("2.785", d.texto(new BigDecimal("2.785000"), d.costoIndirecto()));
        assertEquals("24.541", d.texto(new BigDecimal("24.541000"), d.costoTotal()));
        assertEquals("24.54", d.texto(new BigDecimal("24.540000"), d.precioUnitario()));
        assertEquals("0.0000", d.formatoExcel(d.subtotal()));
        assertEquals("0.00####", d.formatoExcel(d.fila()));

        var a5 = DecimalesApu.de(PRECIO_A_5, 2);
        assertEquals("21.75", a5.texto(new BigDecimal("21.750000"), a5.costoDirecto())); // suma de filas a 2
        assertEquals("24.533957", a5.texto(new BigDecimal("24.533957"), a5.costoTotal()));
        assertEquals("24.53390", a5.texto(new BigDecimal("24.533900"), a5.precioUnitario()));
    }

    /** 10.5 × 21.49964 = 225.74622; un precio 21.50000 conserva sus 5 decimales. */
    @Test
    void el_presupuesto_imprime_el_precio_a_5_decimales() throws Exception {
        for (String formato : List.of("xlsx", "pdf-vertical")) {
            var base = load("presupuesto-p2-" + formato);
            var rubros = List.of(rubro(base, "A", "21.499640", "225.746220"), rubro(base, "B", "21.500000", "225.75"));
            var capitulo = new Capitulo(
                    Projections.id(1), "1", "Obra", (short) 1, new BigDecimal("451.49622"), List.of(), rubros);
            var documento = con(base, PRECIO_A_5, List.of(capitulo));
            String texto = formato.equals("xlsx")
                    ? String.join("\n", celdas(PresupuestoXlsxRenderer.renderizar(documento)))
                    : textoPdf(PresupuestoPdfRenderer.renderizar(documento));
            for (String esperado : List.of("21.49964", "225.74622", "21.50000", "225.75")) {
                assertTrue(texto.contains(esperado), () -> formato + ": falta " + esperado + "\n" + texto);
            }
        }
    }

    @Test
    void el_cronograma_imprime_el_precio_con_su_precision_y_el_dinero_a_2() throws Exception {
        var fila = CronogramaFixtures.row(
                "1.1",
                "R1",
                "Rubro",
                "u",
                "10.500000",
                "21.499640",
                "225.746220",
                "100.0000",
                CronogramaFixtures.percentages("100.0000"),
                Map.of(1, "225.746220"));
        var s = CronogramaFixtures.sheet("P", "Proyecto", 1, List.of(fila));
        var a5 = new Sheet(
                s.projectCode(),
                s.projectName(),
                s.year(),
                s.timeUnit(),
                s.periodCount(),
                s.startDate(),
                s.institution(),
                s.subdirection(),
                s.moneyPrecision(),
                s.percentagePrecision(),
                s.rows(),
                s.chapters(),
                s.totals(),
                5);

        assertEquals(2, s.unitPricePrecision(), "sin precisión propia usa la del dinero");
        String excel = String.join("\n", celdas(CronogramaXlsxRenderer.renderizar(CronogramaFixtures.xlsx(a5))));
        String pdf = textoPdf(CronogramaPdfRenderer.renderizar(CronogramaFixtures.pdf(a5, "a3")));
        for (String texto : List.of(excel, pdf)) {
            assertTrue(texto.contains("21.49964"), texto);
            assertTrue(texto.contains("225.75"), texto);
        }
    }

    /** 213.785 a 2 decimales sería 213.79, y 213.79 × 20.328 no da 4 345.82. */
    @Test
    void el_cronograma_imprime_la_cantidad_con_todos_sus_decimales() throws Exception {
        var filas = List.of(
                fila("1", "213.785000", "20.328000", "4345.820000"),
                fila("2", "0.005000", "2.000000", "0.010000"),
                fila("3", "12.000000", "2.000000", "24.000000"),
                fila("4", null, null, null));
        var s = CronogramaFixtures.sheet("P", "Proyecto", 1, filas);

        try (var wb = new XSSFWorkbook(
                new ByteArrayInputStream(CronogramaXlsxRenderer.renderizar(CronogramaFixtures.xlsx(s))))) {
            var hoja = wb.getSheetAt(0);
            var formato = new DataFormatter(Locale.US);
            assertEquals("213.785000", hoja.getRow(4).getCell(4).getRawValue());
            assertEquals("213.785", formato.formatCellValue(hoja.getRow(4).getCell(4)));
            assertEquals("4345.820000", hoja.getRow(4).getCell(6).getRawValue());
            assertEquals("0.005", formato.formatCellValue(hoja.getRow(5).getCell(4)));
            assertEquals("12.00", formato.formatCellValue(hoja.getRow(6).getCell(4)));
            assertEquals(CellType.BLANK, hoja.getRow(7).getCell(4).getCellType());
        }
        String pdf = textoPdf(CronogramaPdfRenderer.renderizar(CronogramaFixtures.pdf(s, "a3")));
        assertTrue(pdf.contains("213.785 20.33 4345.82"), pdf);
        assertTrue(pdf.contains("0.005 2.00"), pdf);
        assertTrue(pdf.contains("12.00 2.00"), pdf);
    }

    private static SheetRow fila(String item, String cantidad, String precio, String total) {
        return CronogramaFixtures.row(
                item,
                "R" + item,
                "Rubro",
                "u",
                cantidad,
                precio,
                total,
                "25.0000",
                CronogramaFixtures.percentages((String) null),
                Map.of());
    }

    private static Rubro rubro(DocumentProjectionV1 base, String codigo, String precio, String total) {
        return new Rubro(
                Projections.id(codigo.charAt(0)),
                Projections.id(codigo.charAt(0) + 100),
                "1." + codigo,
                codigo,
                "Rubro " + codigo,
                "u",
                new BigDecimal("10.5"),
                new BigDecimal(precio),
                new BigDecimal(total));
    }

    private static DocumentProjectionV1 con(DocumentProjectionV1 source, Redondeo regla, List<Capitulo> capitulos) {
        Snapshot s = source.snapshot();
        Parametros p = s.parametros();
        var parametros = new Parametros(
                p.porcentajeHerramientaMenor(),
                p.porcentajeIndirecto(),
                p.ciIndividualHabilitado(),
                p.iva(),
                p.moneda(),
                p.mostrarSeccionesVacias(),
                p.sufijosSeccionActivos(),
                p.mostrarSubtotalesSeccion(),
                p.mostrarSubtotalesPie(),
                p.mostrarNombreProyectoHeader(),
                p.enumerarApus(),
                p.mensajeFooter(),
                p.modoCodigoRubro(),
                regla);
        return new DocumentProjectionV1(
                source.schemaVersion(),
                source.documento(),
                source.formato(),
                source.opciones(),
                new Snapshot(
                        s.presupuestoId(),
                        s.version(),
                        s.vigente(),
                        s.notas(),
                        s.total(),
                        s.proyecto(),
                        parametros,
                        s.display(),
                        s.firmantes(),
                        capitulos,
                        s.apus(),
                        s.apuRender()));
    }

    private static String textoPdf(byte[] bytes) throws Exception {
        try (var pdf = Loader.loadPDF(bytes)) {
            return new PDFTextStripper().getText(pdf);
        }
    }

    /** Lo que se ve en cada celda y el valor guardado de las numéricas. */
    private static List<String> celdas(byte[] bytes) throws Exception {
        var out = new ArrayList<String>();
        var formato = new DataFormatter(Locale.US);
        try (var wb = new XSSFWorkbook(new ByteArrayInputStream(bytes))) {
            for (var hoja : wb)
                for (var fila : hoja)
                    for (var celda : fila) {
                        out.add(celda.getAddress() + "=" + formato.formatCellValue(celda));
                        if (celda.getCellType() == CellType.NUMERIC)
                            out.add(String.valueOf(celda.getNumericCellValue()));
                    }
        }
        return out;
    }
}
