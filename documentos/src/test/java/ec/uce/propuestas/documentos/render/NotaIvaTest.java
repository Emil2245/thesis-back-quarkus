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
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

/** El presupuesto dice una sola vez que los precios no incluyen IVA. */
class NotaIvaTest {
    private static final String NOTA = "Nota: los precios no incluyen IVA";

    @ParameterizedTest
    @NullSource
    @ValueSource(
            strings = {
                "",
                "Este precio no incluye IVA",
                "ESTE PRECIO NO INCLUYE IVA.",
                "Los precios no incluyen el IVA",
                "Nota: los precios no incluyen IVA"
            })
    void siElMensajeSoloDiceEsoQuedaLaNota(String mensaje) throws Exception {
        for (String texto : documentos(mensaje)) {
            assertEquals(1, veces(texto), texto);
            assertTrue(texto.contains(NOTA), texto);
        }
    }

    @Test
    void unMensajeQueAnadeAlgoMasSeImprimeEnteroYSinLaNota() throws Exception {
        String mensaje = "Estos precios no incluyen IVA y valen por 60 días";
        for (String texto : documentos(mensaje)) {
            assertEquals(1, veces(texto), texto);
            assertTrue(texto.contains(mensaje), texto);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"Oferta válida por 60 días", "El transporte no incluye IVA", "Los precios incluyen IVA"})
    void otroMensajeNoQuitaLaNota(String mensaje) throws Exception {
        for (String texto : documentos(mensaje)) {
            assertTrue(texto.contains(NOTA), texto);
            assertTrue(texto.contains(mensaje), texto);
        }
    }

    private static int veces(String texto) {
        return texto.split("(?i)no incluyen?( el)? IVA", -1).length - 1;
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
