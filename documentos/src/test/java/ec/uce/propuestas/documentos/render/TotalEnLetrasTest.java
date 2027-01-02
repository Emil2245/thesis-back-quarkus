package ec.uce.propuestas.documentos.render;

import static ec.uce.propuestas.documentos.render.Projections.load;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import ec.uce.propuestas.documentos.contract.DocumentProjectionV1;
import ec.uce.propuestas.documentos.contract.DocumentProjectionV1.Display;
import ec.uce.propuestas.documentos.contract.DocumentProjectionV1.Snapshot;
import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

/** Línea de la oferta del modelo de 2026: si el número y las letras difieren, valen las letras (plan 067). */
class TotalEnLetrasTest {

    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            0.00          | 0.00          | CERO CON 00/100 DÓLARES DE LOS ESTADOS UNIDOS DE AMÉRICA
            1.00          | 1.00          | UNO CON 00/100 DÓLARES DE LOS ESTADOS UNIDOS DE AMÉRICA
            1.01          | 1.01          | UNO CON 01/100 DÓLARES DE LOS ESTADOS UNIDOS DE AMÉRICA
            16            | 16.00         | DIECISÉIS CON 00/100 DÓLARES DE LOS ESTADOS UNIDOS DE AMÉRICA
            21            | 21.00         | VEINTIUNO CON 00/100 DÓLARES DE LOS ESTADOS UNIDOS DE AMÉRICA
            22            | 22.00         | VEINTIDÓS CON 00/100 DÓLARES DE LOS ESTADOS UNIDOS DE AMÉRICA
            23            | 23.00         | VEINTITRÉS CON 00/100 DÓLARES DE LOS ESTADOS UNIDOS DE AMÉRICA
            26            | 26.00         | VEINTISÉIS CON 00/100 DÓLARES DE LOS ESTADOS UNIDOS DE AMÉRICA
            31            | 31.00         | TREINTA Y UNO CON 00/100 DÓLARES DE LOS ESTADOS UNIDOS DE AMÉRICA
            99.995        | 100.00        | CIEN CON 00/100 DÓLARES DE LOS ESTADOS UNIDOS DE AMÉRICA
            100           | 100.00        | CIEN CON 00/100 DÓLARES DE LOS ESTADOS UNIDOS DE AMÉRICA
            101           | 101.00        | CIENTO UNO CON 00/100 DÓLARES DE LOS ESTADOS UNIDOS DE AMÉRICA
            500           | 500.00        | QUINIENTOS CON 00/100 DÓLARES DE LOS ESTADOS UNIDOS DE AMÉRICA
            700           | 700.00        | SETECIENTOS CON 00/100 DÓLARES DE LOS ESTADOS UNIDOS DE AMÉRICA
            900           | 900.00        | NOVECIENTOS CON 00/100 DÓLARES DE LOS ESTADOS UNIDOS DE AMÉRICA
            1000          | 1000.00       | MIL CON 00/100 DÓLARES DE LOS ESTADOS UNIDOS DE AMÉRICA
            1001          | 1001.00       | MIL UNO CON 00/100 DÓLARES DE LOS ESTADOS UNIDOS DE AMÉRICA
            21000         | 21000.00      | VEINTIÚN MIL CON 00/100 DÓLARES DE LOS ESTADOS UNIDOS DE AMÉRICA
            31000         | 31000.00      | TREINTA Y UN MIL CON 00/100 DÓLARES DE LOS ESTADOS UNIDOS DE AMÉRICA
            100000        | 100000.00     | CIEN MIL CON 00/100 DÓLARES DE LOS ESTADOS UNIDOS DE AMÉRICA
            395115.3155   | 395115.32     | TRESCIENTOS NOVENTA Y CINCO MIL CIENTO QUINCE CON 32/100 DÓLARES DE LOS ESTADOS UNIDOS DE AMÉRICA
            1000000       | 1000000.00    | UN MILLÓN DE DÓLARES DE LOS ESTADOS UNIDOS DE AMÉRICA CON 00/100
            1000000.50    | 1000000.50    | UN MILLÓN CON 50/100 DÓLARES DE LOS ESTADOS UNIDOS DE AMÉRICA
            1000001       | 1000001.00    | UN MILLÓN UNO CON 00/100 DÓLARES DE LOS ESTADOS UNIDOS DE AMÉRICA
            2000000       | 2000000.00    | DOS MILLONES DE DÓLARES DE LOS ESTADOS UNIDOS DE AMÉRICA CON 00/100
            3299999.91    | 3299999.91    | TRES MILLONES DOSCIENTOS NOVENTA Y NUEVE MIL NOVECIENTOS NOVENTA Y NUEVE CON 91/100 DÓLARES DE LOS ESTADOS UNIDOS DE AMÉRICA
            3299999.905614 | 3299999.91   | TRES MILLONES DOSCIENTOS NOVENTA Y NUEVE MIL NOVECIENTOS NOVENTA Y NUEVE CON 91/100 DÓLARES DE LOS ESTADOS UNIDOS DE AMÉRICA
            21000000      | 21000000.00   | VEINTIÚN MILLONES DE DÓLARES DE LOS ESTADOS UNIDOS DE AMÉRICA CON 00/100
            101000000     | 101000000.00  | CIENTO UN MILLONES DE DÓLARES DE LOS ESTADOS UNIDOS DE AMÉRICA CON 00/100
            1000000000    | 1000000000.00 | MIL MILLONES DE DÓLARES DE LOS ESTADOS UNIDOS DE AMÉRICA CON 00/100
            1021000001.10 | 1021000001.10 | MIL VEINTIÚN MILLONES UNO CON 10/100 DÓLARES DE LOS ESTADOS UNIDOS DE AMÉRICA
            1000000000000 | 1000000000000.00 | UN BILLÓN DE DÓLARES DE LOS ESTADOS UNIDOS DE AMÉRICA CON 00/100
            """)
    void numero_y_letras(BigDecimal total, String numero, String letras) {
        assertEquals(
                "PRECIO TOTAL DE LA OFERTA: " + numero + ", sin IVA (" + letras + ")",
                TotalEnLetras.linea(total, "USD"));
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", "  ", "USD", "usd"})
    void sin_moneda_son_dolares(String moneda) {
        assertEquals(
                "PRECIO TOTAL DE LA OFERTA: 2.50, sin IVA (DOS CON 50/100 DÓLARES DE LOS ESTADOS UNIDOS DE AMÉRICA)",
                TotalEnLetras.linea(new BigDecimal("2.5"), moneda));
    }

    @Test
    void otra_moneda_va_con_su_codigo() {
        assertEquals(
                "PRECIO TOTAL DE LA OFERTA: 21.05, sin IVA (VEINTIUNO CON 05/100 EUR)",
                TotalEnLetras.linea(new BigDecimal("21.05"), "EUR"));
        assertEquals(
                "PRECIO TOTAL DE LA OFERTA: 1000000.00, sin IVA (UN MILLÓN DE EUR CON 00/100)",
                TotalEnLetras.linea(new BigDecimal("1000000"), "EUR"));
    }

    @Test
    void las_letras_se_leen_como_el_mismo_numero() {
        for (long n = 0; n < 10_000; n++) comprobar(n);
        for (long n = 10_000; n < 3_000_000_000L; n += 1 + n / 997) comprobar(n);
    }

    private static void comprobar(long n) {
        String linea = TotalEnLetras.linea(new BigDecimal(n + ".07"), "X");
        String letras = linea.substring(linea.indexOf('(') + 1, linea.indexOf(" CON 07/100 X)"));
        assertEquals(n, leer(letras), letras);
        // «uno» no va ante mil ni millones, «un mil» tampoco se dice solo y «cien» no lleva nada menor detrás.
        assertFalse(letras.matches(".*UNO MIL.*|UN MIL( .*)?|.*(MILLÓN|MILLONES) UN MIL( .*)?"), letras);
        assertFalse(letras.matches(".*\\bCIEN (?!MIL).*"), letras);
    }

    private static final Map<String, Integer> VALOR = Map.ofEntries(
            Map.entry("CERO", 0),
            Map.entry("UN", 1),
            Map.entry("UNO", 1),
            Map.entry("DOS", 2),
            Map.entry("TRES", 3),
            Map.entry("CUATRO", 4),
            Map.entry("CINCO", 5),
            Map.entry("SEIS", 6),
            Map.entry("SIETE", 7),
            Map.entry("OCHO", 8),
            Map.entry("NUEVE", 9),
            Map.entry("DIEZ", 10),
            Map.entry("ONCE", 11),
            Map.entry("DOCE", 12),
            Map.entry("TRECE", 13),
            Map.entry("CATORCE", 14),
            Map.entry("QUINCE", 15),
            Map.entry("DIECISÉIS", 16),
            Map.entry("DIECISIETE", 17),
            Map.entry("DIECIOCHO", 18),
            Map.entry("DIECINUEVE", 19),
            Map.entry("VEINTE", 20),
            Map.entry("VEINTIUNO", 21),
            Map.entry("VEINTIÚN", 21),
            Map.entry("VEINTIDÓS", 22),
            Map.entry("VEINTITRÉS", 23),
            Map.entry("VEINTICUATRO", 24),
            Map.entry("VEINTICINCO", 25),
            Map.entry("VEINTISÉIS", 26),
            Map.entry("VEINTISIETE", 27),
            Map.entry("VEINTIOCHO", 28),
            Map.entry("VEINTINUEVE", 29),
            Map.entry("TREINTA", 30),
            Map.entry("CUARENTA", 40),
            Map.entry("CINCUENTA", 50),
            Map.entry("SESENTA", 60),
            Map.entry("SETENTA", 70),
            Map.entry("OCHENTA", 80),
            Map.entry("NOVENTA", 90),
            Map.entry("CIEN", 100),
            Map.entry("CIENTO", 100),
            Map.entry("DOSCIENTOS", 200),
            Map.entry("TRESCIENTOS", 300),
            Map.entry("CUATROCIENTOS", 400),
            Map.entry("QUINIENTOS", 500),
            Map.entry("SEISCIENTOS", 600),
            Map.entry("SETECIENTOS", 700),
            Map.entry("OCHOCIENTOS", 800),
            Map.entry("NOVECIENTOS", 900));

    /** Suma palabra por palabra; una que no esté en la lista es un error. */
    private static long leer(String letras) {
        long millones = 0, miles = 0, grupo = 0;
        for (String palabra : letras.split(" ")) {
            switch (palabra) {
                case "Y" -> {}
                case "MIL" -> {
                    miles = Math.max(grupo, 1) * 1000;
                    grupo = 0;
                }
                case "MILLÓN", "MILLONES" -> {
                    millones = (miles + grupo) * 1_000_000;
                    miles = grupo = 0;
                }
                default -> grupo += VALOR.get(palabra);
            }
        }
        return millones + miles + grupo;
    }

    /** La línea lleva 2 decimales con cualquier precisión de pantalla; la fila TOTAL sigue con la suya. */
    @Test
    void el_excel_y_el_pdf_llevan_la_misma_linea_entera() throws Exception {
        String linea = "PRECIO TOTAL DE LA OFERTA: 3777777.78, sin IVA (TRES MILLONES SETECIENTOS SETENTA Y SIETE MIL "
                + "SETECIENTOS SETENTA Y SIETE CON 78/100 DÓLARES DE LOS ESTADOS UNIDOS DE AMÉRICA)";
        for (var caso : Map.of(0, "3777778", 2, "3777777.78", 3, "3777777.777", 4, "3777777.7770")
                .entrySet()) {
            try (var libro = new XSSFWorkbook(new ByteArrayInputStream(
                    PresupuestoXlsxRenderer.renderizar(con(load("presupuesto-p2-xlsx"), caso.getKey()))))) {
                var hoja = libro.getSheetAt(0);
                int fila = 0;
                while (!"TOTAL".equals(hoja.getRow(fila).getCell(0).getStringCellValue())) fila++;
                assertEquals(
                        caso.getValue(),
                        new DataFormatter(Locale.US)
                                .formatCellValue(hoja.getRow(fila).getCell(6)));
                var oferta = hoja.getRow(fila + 1);
                assertEquals(linea, oferta.getCell(0).getStringCellValue());
                assertTrue(oferta.getCell(0).getCellStyle().getWrapText());
                int ancho = 0;
                for (int c = 0; c < 8; c++) ancho += hoja.getColumnWidth(c) / 256;
                // En negrita caben menos.
                assertTrue(oferta.getHeightInPoints() >= HojaExcel.alto(linea, ancho * 92 / 100), "alto");
            }
            for (String orientacion : List.of("vertical", "horizontal")) {
                try (var pdf = Loader.loadPDF(PresupuestoPdfRenderer.renderizar(
                        con(load("presupuesto-p2-pdf-" + orientacion), caso.getKey())))) {
                    String texto = new PDFTextStripper().getText(pdf).replaceAll("\\s+", " ");
                    assertTrue(texto.contains(linea), texto);
                    assertTrue(texto.contains("TOTAL " + caso.getValue() + " "), texto);
                }
            }
        }
    }

    private static DocumentProjectionV1 con(DocumentProjectionV1 d, int precision) {
        Snapshot s = d.snapshot();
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
                        new BigDecimal("3777777.777"),
                        s.proyecto(),
                        s.parametros(),
                        new Display(precision, 4),
                        List.of(),
                        s.capitulos(),
                        s.apus(),
                        s.apuRender()));
    }
}
