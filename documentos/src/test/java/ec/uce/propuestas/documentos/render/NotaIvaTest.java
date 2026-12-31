package ec.uce.propuestas.documentos.render;

import static ec.uce.propuestas.documentos.render.Projections.load;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import ec.uce.propuestas.documentos.contract.DocumentProjectionV1;
import ec.uce.propuestas.documentos.contract.DocumentProjectionV1.Parametros;
import ec.uce.propuestas.documentos.contract.DocumentProjectionV1.Snapshot;
import java.io.ByteArrayInputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

/** El APU y el presupuesto dicen una sola vez que los precios no incluyen IVA. */
class NotaIvaTest {
    private static final String NOTA = "ESTE PRECIO NO INCLUYE IVA.";
    private static final String OFERTA = "PRECIO TOTAL DE LA OFERTA: 4321.99, sin IVA";

    @ParameterizedTest
    @NullSource
    @ValueSource(
            strings = {
                "",
                "Este precio no incluye IVA",
                "ESTE PRECIO NO INCLUYE IVA.",
                "Los precios no incluyen el IVA",
                "Nota: los precios no incluyen IVA",
                "VALORES NO INCLUYEN IVA",
                "Precio sin IVA",
                "Precios unitarios sin I.V.A.",
                "El precio total no incluye IVA",
                "Los precios no incluyen el impuesto al valor agregado",
                "Este valor no incluye el Impuesto al Valor Agregado (IVA).",
                "Los precios de esta oferta no incluyen IVA",
                "El valor total del presupuesto no incluye IVA",
                "No incluye IVA"
            })
    void siElMensajeSoloDiceEsoSaleUnaSolaVez(String mensaje) throws Exception {
        assertEquals(List.of(NOTA), NotaIva.conNota(mensaje));
        for (String texto : documentos(mensaje)) {
            assertEquals(1, veces(texto, "IVA"), texto);
            assertEquals(1, veces(texto, OFERTA), texto);
        }
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "Estos precios no incluyen IVA y valen por 60 días",
                "VALORES NO INCLUYEN IVA NI TRANSPORTE",
                "Precio sin IVA, válido por 60 días",
                "El precio total no incluye el impuesto al valor agregado. Entrega en obra."
            })
    void unMensajeQueAnadeAlgoMasSeImprimeEnteroYSinLaNota(String mensaje) throws Exception {
        assertEquals(List.of(mensaje), NotaIva.conNota(mensaje));
        for (String texto : documentos(mensaje)) {
            assertEquals(1, veces(texto, mensaje), texto);
            assertEquals(1, veces(texto, OFERTA), texto);
        }
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "Oferta válida por 60 días",
                "El transporte no incluye IVA",
                "Los precios incluyen IVA",
                "El precio incluye el impuesto al valor agregado",
                "Los valores incluyen IVA",
                "El precio incluye IVA, el transporte va sin IVA",
                "El precio del transporte no incluye IVA",
                "No incluye IVA el transporte"
            })
    void otroMensajeNoQuitaLaNota(String mensaje) throws Exception {
        assertEquals(List.of(NOTA, mensaje), NotaIva.conNota(mensaje));
        for (String texto : documentos(mensaje)) {
            assertEquals(1, veces(texto, OFERTA), texto);
            assertTrue(texto.contains(mensaje), texto);
        }
    }

    private static int veces(String texto, String buscado) {
        return texto.split(Pattern.quote(buscado), -1).length - 1;
    }

    private static List<String> documentos(String mensaje) throws Exception {
        var excel = new ArrayList<String>();
        try (var wb = new XSSFWorkbook(new ByteArrayInputStream(
                PresupuestoXlsxRenderer.renderizar(con(load("presupuesto-firmantes-xlsx"), mensaje))))) {
            for (var row : wb.getSheetAt(0))
                for (var cell : row) if (cell.getCellType() == CellType.STRING) excel.add(cell.getStringCellValue());
        }
        try (var pdf =
                Loader.loadPDF(PresupuestoPdfRenderer.renderizar(con(load("presupuesto-firmantes-pdf"), mensaje)))) {
            return List.of(String.join("\n", excel), new PDFTextStripper().getText(pdf));
        }
    }

    private static DocumentProjectionV1 con(DocumentProjectionV1 d, String mensaje) {
        Snapshot s = d.snapshot();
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
                mensaje,
                p.modoCodigoRubro(),
                p.redondeo());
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
                        s.total(),
                        s.proyecto(),
                        parametros,
                        s.display(),
                        s.firmantes(),
                        s.capitulos(),
                        s.apus(),
                        s.apuRender()));
    }
}
