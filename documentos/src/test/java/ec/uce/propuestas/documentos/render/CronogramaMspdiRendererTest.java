package ec.uce.propuestas.documentos.render;

import static org.junit.jupiter.api.Assertions.*;

import ec.uce.propuestas.documentos.contract.CronogramaProjectionV1;
import ec.uce.propuestas.documentos.contract.CronogramaProjectionV1.Mspdi;
import ec.uce.propuestas.documentos.contract.CronogramaProjectionV1.MspdiRow;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import org.junit.jupiter.api.Test;

class CronogramaMspdiRendererTest {
    @Test
    void rendersCapturedValuesAndEscapesHostileText() throws Exception {
        String hostile = "<&\"' > </Name><Injected>injection</Injected>";
        var row = new MspdiRow(
                "00000000-0000-0000-0000-000000000002",
                "1.1",
                hostile,
                hostile,
                "m²",
                "2.123456",
                "3.123456",
                "6.123456",
                "4.0000",
                List.of(1, 3),
                List.of("10.0000", "90.0000"));
        var mspdi = new Mspdi(
                "00000000-0000-0000-0000-000000000001", "P", hostile, 2025, "SEMANA", 3, "2025-01-02", List.of(row));
        var projection = new CronogramaProjectionV1(1, "mspdi", null, null, mspdi);

        byte[] bytes = CronogramaMspdiRenderer.renderizar(projection);
        var factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
        factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
        var doc = factory.newDocumentBuilder().parse(new ByteArrayInputStream(bytes));
        String ns = "http://schemas.microsoft.com/project/2007";
        assertEquals("Project", doc.getDocumentElement().getLocalName());
        assertEquals(ns, doc.getDocumentElement().getNamespaceURI());
        assertEquals("12", doc.getElementsByTagNameNS(ns, "SaveVersion").item(0).getTextContent());
        assertEquals(hostile, doc.getElementsByTagNameNS(ns, "Name").item(0).getTextContent());
        assertEquals(0, doc.getElementsByTagNameNS(ns, "Injected").getLength());
        assertTrue(new String(bytes, StandardCharsets.UTF_8).contains("&lt;"));
        assertEquals(1, doc.getElementsByTagNameNS(ns, "Task").getLength());
        assertEquals("612.3456", doc.getElementsByTagNameNS(ns, "Cost").item(0).getTextContent());
        assertTrue(
                doc.getElementsByTagNameNS(ns, "Notes").item(0).getTextContent().contains("1:10.0000;3:90.0000"));
        assertEquals(0, doc.getElementsByTagNameNS(ns, "PredecessorLink").getLength());
        assertEquals(0, doc.getElementsByTagNameNS(ns, "Assignment").getLength());
    }

    /** H-4.3: el costo de la tarea es el total del rubro, en centésimas, y el esquema es una lista plana. */
    @Test
    void elCostoFijoEsElTotalDelRubroYElEsquemaCorrespondeAlNivel() throws Exception {
        var rows = List.of(fila(2, "7.2", "20.000000", "12.340000", "246.800000"), fila(3, "7.10", "3", "0.5", "1.5"));
        var mspdi =
                new Mspdi("00000000-0000-0000-0000-000000000001", "P", "Obra", 2025, "SEMANA", 1, "2025-01-02", rows);
        var factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);
        var doc = factory.newDocumentBuilder()
                .parse(new ByteArrayInputStream(
                        CronogramaMspdiRenderer.renderizar(new CronogramaProjectionV1(1, "mspdi", null, null, mspdi))));

        assertEquals(List.of("24680", "150"), importes(doc, "FixedCost"));
        assertEquals(List.of("24680", "150"), importes(doc, "Cost"));
        assertEquals(List.of("7.2", "7.10"), textos(doc, "WBS"));
        assertEquals(List.of("1", "1"), textos(doc, "OutlineLevel"));
        assertEquals(List.of("1", "2"), textos(doc, "OutlineNumber"));
    }

    /** H-4.6: cada dato va a un campo de Project de su tipo; antes, la unidad y el ítem iban a campos de fecha. */
    @Test
    void losCamposPersonalizadosUsanElIdentificadorDeSuTipo() throws Exception {
        var mspdi = new Mspdi(
                "00000000-0000-0000-0000-000000000001",
                "P",
                "Obra",
                2025,
                "SEMANA",
                1,
                "2025-01-02",
                List.of(fila(2, "7.2", "20.000000", "12.340000", "246.800000")));
        var factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);
        var doc = factory.newDocumentBuilder()
                .parse(new ByteArrayInputStream(
                        CronogramaMspdiRenderer.renderizar(new CronogramaProjectionV1(1, "mspdi", null, null, mspdi))));

        var ids = textos(doc, "FieldID");
        var valores = textos(doc, "Value");
        var campos = new java.util.LinkedHashMap<String, String>();
        for (int i = 0; i < ids.size(); i++) campos.put(ids.get(i), valores.get(i));
        assertEquals(
                java.util.Map.of(
                        "188743731", "R2", // Text1: código
                        "188743734", "u", // Text2: unidad
                        "188743737", "7.2", // Text3: ítem
                        "188743740", "1:100.0000", // Text4: períodos
                        "188743767", "50.0000", // Number1: peso
                        "188743768", "20.000000", // Number2: cantidad
                        "188743786", "1234"), // Cost1: precio unitario, en centésimas
                campos);
    }

    private static MspdiRow fila(int id, String item, String cantidad, String precio, String total) {
        return new MspdiRow(
                "00000000-0000-0000-0000-00000000000" + id,
                item,
                "R" + id,
                "Rubro " + id,
                "u",
                cantidad,
                precio,
                total,
                "50.0000",
                List.of(1),
                List.of("100.0000"));
    }

    private static List<String> importes(org.w3c.dom.Document doc, String nombre) {
        return textos(doc, nombre).stream()
                .map(v -> new java.math.BigDecimal(v).stripTrailingZeros().toPlainString())
                .toList();
    }

    private static List<String> textos(org.w3c.dom.Document doc, String nombre) {
        var nodos = doc.getElementsByTagNameNS("http://schemas.microsoft.com/project/2007", nombre);
        return java.util.stream.IntStream.range(0, nodos.getLength())
                .mapToObj(i -> nodos.item(i).getTextContent())
                .toList();
    }

    @Test
    void rejectsInvalidXmlCharactersInsteadOfEmittingAnUnparseablePrivateObject() {
        var row = new MspdiRow(
                "019a0000-0000-7000-8000-000000000002",
                "1",
                "R1",
                "bad" + (char) 1 + "xml",
                "u",
                "1.000000",
                "1.000000",
                "1.000000",
                "100.0000",
                List.of(1),
                List.of("100.0000"));
        var mspdi = new Mspdi(
                "019a0000-0000-7000-8000-000000000001", "P1", "Project", 2025, "SEMANA", 1, "2025-01-01", List.of(row));
        var projection = new CronogramaProjectionV1(1, "mspdi", null, null, mspdi);
        assertThrows(IllegalArgumentException.class, () -> CronogramaMspdiRenderer.renderizar(projection));
    }

    @Test
    void rejectsNullProjection() {
        assertThrows(IllegalArgumentException.class, () -> CronogramaMspdiRenderer.renderizar(null));
    }
}
