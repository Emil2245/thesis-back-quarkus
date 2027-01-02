package ec.uce.propuestas.documentos.render;

import ec.uce.propuestas.documentos.contract.DocumentProjectionV1;
import ec.uce.propuestas.documentos.contract.DocumentProjectionV1.Capitulo;
import ec.uce.propuestas.documentos.contract.DocumentProjectionV1.Firmante;
import ec.uce.propuestas.documentos.contract.DocumentProjectionV1.Snapshot;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Objects;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.HorizontalAlignment;
import org.apache.poi.ss.usermodel.VerticalAlignment;
import org.apache.poi.ss.util.CellRangeAddress;
import org.apache.poi.xssf.usermodel.XSSFCell;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;

/** Presents projected budget values without accessing or recalculating domain data. */
public final class PresupuestoXlsxRenderer {
    private static final String[] CABECERAS = {
        "Ítem", "Código", "Descripción", "Unidad", "Cantidad", "P.Unitario", "P.Total", PiePresupuesto.PESO_RELATIVO
    };

    private static final int[] ANCHOS = {12, 18, 44, 10, 20, 20, 20, 19};
    /** Las primeras llevan texto; las demás, números. */
    private static final int TEXTOS = 4;

    private static final int ULTIMA = CABECERAS.length - 1;
    private static final int P_TOTAL = ULTIMA - 1;

    private PresupuestoXlsxRenderer() {}

    public static byte[] renderizar(DocumentProjectionV1 projection) {
        Snapshot snapshot = Objects.requireNonNull(projection).snapshot();
        try (var wb = new XSSFWorkbook();
                var out = new ByteArrayOutputStream()) {
            var sh = wb.createSheet("Presupuesto");
            int precision = snapshot.display().precision();
            CellStyle parrafo = estilo(wb, false, false, precision);
            CellStyle parrafoNegrita = estilo(wb, true, false, precision);
            CellStyle texto = conBordes(wb, parrafo);
            CellStyle numero = conBordes(estilo(wb, false, true, precision));
            CellStyle subtotal = conBordes(estilo(wb, true, true, precision));
            // Las filas y los capítulos muestran todos sus decimales; solo el TOTAL se imprime redondeado.
            var completo = wb.createDataFormat().getFormat(NumeroImpreso.formatoExcel(precision));
            numero.setDataFormat(completo);
            subtotal.setDataFormat(completo);
            CellStyle precioUnitario = numero;
            CellStyle renglon = numero;
            var regla = snapshot.parametros().redondeo();
            if (regla != null) {
                precioUnitario = conMinimo(wb, numero, NumeroImpreso.minimo(regla.precioUnitario(), precision));
                renglon = conMinimo(wb, numero, NumeroImpreso.minimo(regla.renglon(), precision));
            }
            CellStyle titulo = conBordes(wb, parrafoNegrita);
            CellStyle total = conBordes(estilo(wb, true, true, precision));
            // El valor llega completo y el formato fija los decimales, como en el cronograma.
            int precisionPeso = snapshot.display().precisionPorcentaje();
            CellStyle peso = conBordes(estilo(wb, false, true, precisionPeso));
            CellStyle pesoTotal = conBordes(estilo(wb, true, true, precisionPeso));
            CellStyle[] numeros = {numero, precioUnitario, renglon, peso};
            int rowIndex = 0;
            for (String linea : identificacion(snapshot)) {
                var row = sh.createRow(rowIndex++);
                texto(row.createCell(0), linea, parrafoNegrita);
                sh.addMergedRegion(new CellRangeAddress(row.getRowNum(), row.getRowNum(), 0, ULTIMA));
                row.setHeightInPoints(altura(linea, 110));
            }
            int header = rowIndex;
            var cabecera = sh.createRow(rowIndex++);
            for (int c = 0; c <= ULTIMA; c++) texto(cabecera.createCell(c), CABECERAS[c], c < TEXTOS ? titulo : total);
            cabecera.setHeightInPoints(18);
            for (Fila fila : filasPresentacion(snapshot)) {
                var row = sh.createRow(rowIndex++);
                for (int c = 0; c <= ULTIMA; c++) {
                    XSSFCell cell = row.createCell(c);
                    if (c < TEXTOS) {
                        String value = fila.textos().get(c);
                        if (value.isEmpty()) cell.setCellStyle(fila.capitulo() ? titulo : texto);
                        else texto(cell, value, fila.capitulo() ? titulo : texto);
                    } else {
                        BigDecimal value = fila.numeros().get(c - TEXTOS);
                        cell.setCellStyle(fila.capitulo() ? subtotal : numeros[c - TEXTOS]);
                        if (value != null) HojaExcel.numero(cell, value);
                    }
                }
                float height = 0;
                for (int c = 0; c < TEXTOS; c++)
                    height = Math.max(height, HojaExcel.alto(fila.textos().get(c), ANCHOS[c]));
                row.setHeightInPoints(height);
            }
            var cierre = sh.createRow(rowIndex++);
            texto(cierre.createCell(0), "TOTAL", titulo);
            for (int c = 1; c < P_TOTAL; c++) cierre.createCell(c).setCellStyle(titulo);
            sh.addMergedRegion(new CellRangeAddress(cierre.getRowNum(), cierre.getRowNum(), 0, P_TOTAL - 1));
            cierre.setHeightInPoints(18);
            XSSFCell importe = cierre.createCell(P_TOTAL);
            importe.setCellStyle(total);
            HojaExcel.numero(importe, snapshot.total());
            XSSFCell suma = cierre.createCell(ULTIMA);
            suma.setCellStyle(pesoTotal);
            BigDecimal pesos = PiePresupuesto.pesoTotal(snapshot.capitulos());
            if (pesos != null) HojaExcel.numero(suma, pesos);
            // Es texto y no otro número: el importe ya está en la fila TOTAL.
            String oferta =
                    TotalEnLetras.linea(snapshot.total(), snapshot.parametros().moneda());
            var filaOferta = sh.createRow(rowIndex++);
            texto(filaOferta.createCell(0), oferta, parrafoNegrita);
            sh.addMergedRegion(new CellRangeAddress(filaOferta.getRowNum(), filaOferta.getRowNum(), 0, ULTIMA));
            // En negrita caben menos caracteres a lo ancho.
            filaOferta.setHeightInPoints(
                    HojaExcel.alto(oferta, Arrays.stream(ANCHOS).sum() * 92 / 100));
            for (String linea : cierre(snapshot)) {
                var row = sh.createRow(rowIndex++);
                texto(row.createCell(0), linea, parrafo);
                sh.addMergedRegion(new CellRangeAddress(row.getRowNum(), row.getRowNum(), 0, ULTIMA));
                row.setHeightInPoints(altura(linea, 110));
            }
            for (int c = 0; c <= ULTIMA; c++) sh.setColumnWidth(c, ANCHOS[c] * 256);
            sh.setRepeatingRows(new CellRangeAddress(header, header, -1, -1));
            sh.createFreezePane(0, header + 1);
            sh.getPrintSetup().setPaperSize(org.apache.poi.ss.usermodel.PrintSetup.A4_PAPERSIZE);
            sh.getPrintSetup().setFitWidth((short) 1);
            sh.getPrintSetup().setFitHeight((short) 0);
            sh.setFitToPage(true);
            HojaExcel.numerarPaginas(sh);
            wb.setPrintArea(0, 0, ULTIMA, 0, rowIndex - 1);
            HojaExcel.quitarPuntoSuelto(wb);
            wb.write(out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new IllegalStateException("No se pudo generar el XLSX del presupuesto", e);
        }
    }

    private static CellStyle conBordes(XSSFWorkbook wb, CellStyle base) {
        var style = wb.createCellStyle();
        style.cloneStyleFrom(base);
        return conBordes(style);
    }

    private static CellStyle conBordes(CellStyle style) {
        style.setVerticalAlignment(VerticalAlignment.CENTER);
        HojaExcel.bordes(style);
        return style;
    }

    private static CellStyle conMinimo(XSSFWorkbook wb, CellStyle base, int decimales) {
        var style = wb.createCellStyle();
        style.cloneStyleFrom(base);
        style.setDataFormat(wb.createDataFormat().getFormat(NumeroImpreso.formatoExcel(decimales)));
        return style;
    }

    private static CellStyle estilo(XSSFWorkbook wb, boolean bold, boolean numeric, int precision) {
        var style = wb.createCellStyle();
        style.setWrapText(true);
        style.setVerticalAlignment(VerticalAlignment.TOP);
        if (bold) {
            var font = wb.createFont();
            font.setBold(true);
            style.setFont(font);
        }
        if (numeric) {
            style.setAlignment(HorizontalAlignment.RIGHT);
            style.setDataFormat(wb.createDataFormat().getFormat(precision == 0 ? "0" : "0." + "0".repeat(precision)));
        }
        return style;
    }

    private static void texto(XSSFCell cell, String value, CellStyle style) {
        cell.setCellValue(seguro(value));
        cell.setCellStyle(style);
    }

    private static float altura(String value, int width) {
        int lines = 0;
        for (String line : seguro(value).split("\n", -1)) lines += Math.max(1, (line.length() + width - 1) / width);
        return Math.min(409, Math.max(24, lines * 15));
    }

    private static String seguro(String value) {
        return value == null ? "" : value.replaceAll("[\\p{Cc}&&[^\\n\\t]]", "");
    }

    private static List<String> identificacion(Snapshot s) {
        var result = new ArrayList<String>();
        result.add("PRESUPUESTO");
        if (s.proyecto().direccionInstitucional() != null
                && !s.proyecto().direccionInstitucional().isBlank())
            result.add(seguro(s.proyecto().direccionInstitucional()));
        if (s.proyecto().subdireccionInstitucional() != null
                && !s.proyecto().subdireccionInstitucional().isBlank())
            result.add(seguro(s.proyecto().subdireccionInstitucional()));
        result.add("PROYECTO: " + seguro(s.proyecto().nombre()) + " · Código: "
                + seguro(s.proyecto().codigo()));
        result.add("TABLA DE DESCRIPCIÓN DE RUBROS, UNIDADES, CANTIDADES Y PRECIOS");
        result.add("Año: " + s.proyecto().anio() + " · Versión: " + s.version());
        return List.copyOf(result);
    }

    private static List<String> cierre(Snapshot s) {
        var result = new ArrayList<String>();
        String mensaje = s.parametros().mensajeFooter();
        if (s.notas() != null && !s.notas().isBlank()) result.add(seguro(s.notas()));
        var porRol = new LinkedHashMap<String, List<Firmante>>();
        for (var rol : List.of("CONSOLIDADO", "APROBADO")) porRol.put(rol, new ArrayList<>());
        s.firmantes().stream()
                .sorted(Comparator.comparingInt(Firmante::orden).thenComparing(f -> f.id().toString()))
                .forEach(f ->
                        porRol.computeIfAbsent(f.rol(), r -> new ArrayList<>()).add(f));
        porRol.forEach((rol, firmantes) -> {
            if (firmantes.isEmpty()) return;
            boolean conocido = rol.equals("CONSOLIDADO") || rol.equals("APROBADO");
            result.add(seguro(rol) + (conocido ? " POR:" : ":"));
            for (var firma : firmantes) {
                result.add(seguro(firma.nombre()) + "\n" + seguro(firma.cargo()));
                result.add("FIRMA:");
            }
        });
        if (NotaIva.tieneAlgoMas(mensaje)) result.add(seguro(mensaje));
        return result;
    }

    private record Fila(boolean capitulo, List<String> textos, List<BigDecimal> numeros) {}

    private static List<Fila> filasPresentacion(Snapshot s) {
        var filas = new ArrayList<Fila>();
        for (var capitulo : s.capitulos()) recorrer(capitulo, filas);
        var result = new ArrayList<Fila>();
        for (Fila fila : filas) {
            List<String> chunks = HojaExcel.fragmentos(fila.textos().get(2));
            for (int i = 0; i < chunks.size(); i++) {
                result.add(new Fila(
                        fila.capitulo(),
                        i == 0
                                ? List.of(
                                        fila.textos().get(0),
                                        fila.textos().get(1),
                                        chunks.get(i),
                                        fila.textos().get(3))
                                : List.of("(continuación)", "", chunks.get(i), ""),
                        i == 0 ? fila.numeros() : Collections.nCopies(CABECERAS.length - TEXTOS, null)));
            }
        }
        return List.copyOf(result);
    }

    private static void recorrer(Capitulo c, List<Fila> result) {
        result.add(new Fila(
                true,
                List.of(seguro(c.item()), "", seguro(c.descripcion()), ""),
                Arrays.asList(null, null, c.total(), null)));
        for (var hijo : c.hijos()) recorrer(hijo, result);
        c.rubros().stream()
                .sorted((a, b) -> {
                    int order = compararItem(a.item(), b.item());
                    return order != 0 ? order : a.id().toString().compareTo(b.id().toString());
                })
                .forEach(r -> result.add(new Fila(
                        false,
                        List.of(seguro(r.item()), seguro(r.codigo()), seguro(r.descripcion()), seguro(r.unidad())),
                        Arrays.asList(r.cantidad(), r.precioUnitario(), r.precioTotal(), r.pesoRelativo()))));
    }

    private static int compararItem(String a, String b) {
        String[] aa = seguro(a).split("\\.", -1), bb = seguro(b).split("\\.", -1);
        for (int i = 0; i < Math.min(aa.length, bb.length); i++) {
            int cmp = aa[i].matches("[0-9]+") && bb[i].matches("[0-9]+")
                    ? new BigInteger(aa[i]).compareTo(new BigInteger(bb[i]))
                    : aa[i].compareTo(bb[i]);
            if (cmp != 0) return cmp;
        }
        return Integer.compare(aa.length, bb.length);
    }
}
