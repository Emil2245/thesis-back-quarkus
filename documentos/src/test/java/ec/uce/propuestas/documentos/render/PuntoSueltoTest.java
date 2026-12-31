package ec.uce.propuestas.documentos.render;

import static ec.uce.propuestas.documentos.render.ApuFixtures.xlsx;
import static ec.uce.propuestas.documentos.render.Projections.id;
import static ec.uce.propuestas.documentos.render.Projections.load;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import ec.uce.propuestas.documentos.contract.CronogramaProjectionV1.Sheet;
import ec.uce.propuestas.documentos.contract.DocumentProjectionV1;
import ec.uce.propuestas.documentos.contract.DocumentProjectionV1.ApuBlock;
import ec.uce.propuestas.documentos.contract.DocumentProjectionV1.ApuRow;
import ec.uce.propuestas.documentos.contract.DocumentProjectionV1.Capitulo;
import ec.uce.propuestas.documentos.contract.DocumentProjectionV1.Detalle;
import ec.uce.propuestas.documentos.contract.DocumentProjectionV1.Display;
import ec.uce.propuestas.documentos.contract.DocumentProjectionV1.Rubro;
import ec.uce.propuestas.documentos.contract.DocumentProjectionV1.Snapshot;
import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.xssf.usermodel.XSSFCell;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** Excel escribe «1.» si el formato es {@code 0.###} y el valor es entero; en los tres Excel se lee «1». */
class PuntoSueltoTest {
    private static final List<String> VALORES = List.of("1.000000", "2.5", "0.000000", "100", "-3.00", "0.000123");
    private static final List<String> LEIDOS = List.of("1", "2.5", "0", "100", "-3", "0.000123");

    @ParameterizedTest
    @ValueSource(ints = {0, 2})
    void enElApu(int decimales) throws Exception {
        var base = load("apus-hostil-pestanas");
        var a = base.snapshot().apuRender().getFirst();
        var bloque = a.bloques().getFirst();
        var filas = new ArrayList<ApuRow>();
        for (String valor : VALORES) {
            var d = bloque.filas().getFirst().detalle();
            var n = new BigDecimal(valor);
            filas.add(ApuFixtures.row(
                    new Detalle(d.id(), d.orden(), false, "x", "u", n, n, n, n, n, n, n, null), "Fila " + valor));
        }
        var bloques = List.of(new ApuBlock(
                bloque.tipo(), bloque.etiqueta(), bloque.ordenCapturado(), filas, bloque.subtotal(), true));
        var documento = ApuFixtures.with(
                base,
                null,
                new Display(decimales, 4),
                null,
                List.of(ApuFixtures.copy(a, "A", "Obra", bloques, a.pie())));
        for (String layout : List.of("pestanas", "apilado"))
            comprobar(ApuXlsxRenderer.renderizar(xlsx(documento, layout)), 1);
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 2})
    void enElPresupuesto(int decimales) throws Exception {
        var base = load("presupuesto-p2-xlsx");
        var rubros = new ArrayList<Rubro>();
        for (String valor : VALORES) {
            var n = new BigDecimal(valor);
            rubros.add(new Rubro(id(1), id(2), "1.1", "C", "Rubro", "u", n, n, n));
        }
        var s = base.snapshot();
        var capitulo = new Capitulo(id(3), "1", "Obra", (short) 1, new BigDecimal("7.000000"), List.of(), rubros);
        var documento = new DocumentProjectionV1(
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
                        new Display(decimales, 4),
                        s.firmantes(),
                        List.of(capitulo),
                        s.apus(),
                        s.apuRender()));
        comprobar(PresupuestoXlsxRenderer.renderizar(documento), decimales == 0 ? 4 : -1);
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 2})
    void enElCronograma(int decimales) throws Exception {
        var filas = VALORES.stream()
                .map(valor -> CronogramaFixtures.row(
                        "1",
                        "C",
                        "Rubro",
                        "u",
                        valor,
                        "1",
                        "1",
                        "0",
                        CronogramaFixtures.percentages((String) null),
                        Map.of()))
                .toList();
        var s = CronogramaFixtures.sheet("P", "Proyecto", 1, filas);
        var hoja = new Sheet(
                s.projectCode(),
                s.projectName(),
                s.year(),
                s.timeUnit(),
                s.periodCount(),
                s.startDate(),
                s.institution(),
                s.subdirection(),
                decimales,
                s.percentagePrecision(),
                s.rows(),
                s.chapters(),
                s.totals(),
                decimales);
        comprobar(CronogramaXlsxRenderer.renderizar(CronogramaFixtures.xlsx(hoja)), decimales == 0 ? 4 : -1);
    }

    /** Como mucho dos formatos de cantidad, por muchas filas que haya. */
    @Test
    void noHayUnEstiloPorFila() throws Exception {
        var base = load("apus-hostil-pestanas");
        var a = base.snapshot().apuRender().getFirst();
        var bloque = a.bloques().getFirst();
        var filas = new ArrayList<ApuRow>();
        var estilos = new ArrayList<Integer>();
        for (int i = 1; i <= 300; i++) {
            var d = bloque.filas().getFirst().detalle();
            var n = new BigDecimal(i % 2 == 0 ? i + ".000000" : i + ".5");
            filas.add(ApuFixtures.row(
                    new Detalle(d.id(), d.orden(), false, "x", "u", n, n, n, n, n, n, n, null), "Fila"));
            if (i != 2 && i != 300) continue;
            var bloques = List.of(new ApuBlock(
                    bloque.tipo(),
                    bloque.etiqueta(),
                    bloque.ordenCapturado(),
                    List.copyOf(filas),
                    bloque.subtotal(),
                    true));
            var documento = ApuFixtures.apus(base, List.of(ApuFixtures.copy(a, "A", "Obra", bloques, a.pie())));
            try (var wb = abrir(ApuXlsxRenderer.renderizar(xlsx(documento, "pestanas")))) {
                estilos.add(wb.getNumCellStyles());
            }
        }
        assertEquals(estilos.getFirst(), estilos.getLast());
        assertTrue(estilos.getLast() < 20, "estilos " + estilos);
    }

    private static XSSFWorkbook abrir(byte[] excel) throws Exception {
        return new XSSFWorkbook(new ByteArrayInputStream(excel));
    }

    /** Ninguna celda acaba en punto, y en {@code columna} (si no es -1) se leen y se guardan los valores dados. */
    private static void comprobar(byte[] excel, int columna) throws Exception {
        var formato = new DataFormatter(Locale.US);
        var leidos = new ArrayList<String>();
        var guardados = new ArrayList<String>();
        try (var wb = abrir(excel)) {
            for (var hoja : wb)
                for (var fila : hoja)
                    for (var celda : fila) {
                        if (celda.getCellType() != CellType.NUMERIC) continue;
                        String leido = formato.formatCellValue(celda);
                        assertFalse(leido.matches(".*\\.( ?%)?$"), celda.getAddress() + " " + leido);
                        if (celda.getColumnIndex() != columna) continue;
                        leidos.add(leido);
                        guardados.add(((XSSFCell) celda).getRawValue());
                    }
        }
        if (columna < 0) return;
        assertEquals(LEIDOS, leidos.subList(0, VALORES.size()));
        assertEquals(VALORES, guardados.subList(0, VALORES.size()));
    }
}
