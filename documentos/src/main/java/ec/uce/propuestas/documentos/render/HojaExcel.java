package ec.uce.propuestas.documentos.render;

import java.math.BigDecimal;
import org.apache.poi.xssf.usermodel.XSSFCell;
import org.openxmlformats.schemas.spreadsheetml.x2006.main.STCellType;

/** Lo que comparten los Excel de APU, presupuesto y cronograma. */
final class HojaExcel {
    private HojaExcel() {}

    /** Escribe el decimal tal como llega, con su escala; pasar por {@code double} lo cambiaría. */
    static void numero(XSSFCell celda, BigDecimal valor) {
        celda.getCTCell().setT(STCellType.N);
        celda.getCTCell().setV(valor.toPlainString());
    }
}
