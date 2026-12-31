package ec.uce.propuestas.documentos.render;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.math.BigDecimal;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class NumeroImpresoTest {

    @ParameterizedTest
    @CsvSource({
        "4.750000,2,4.75",
        "5,2,5.00",
        "0.594321,2,0.594321",
        "100.000000,0,100",
        "71.194700,2,71.1947",
        "123.1234567891,2,123.123457",
        "1E+2,2,100.00"
    })
    void conserva_los_decimales_del_valor_y_completa_hasta_el_minimo(BigDecimal valor, int minimo, String impreso) {
        assertEquals(impreso, NumeroImpreso.completo(valor, minimo));
    }

    @Test
    void sin_valor_no_imprime_nada() {
        assertEquals("", NumeroImpreso.completo(null, 2));
    }

    @Test
    void el_formato_de_excel_muestra_los_mismos_decimales() {
        assertEquals("0.00####", NumeroImpreso.formatoExcel(2));
        assertEquals("0.######", NumeroImpreso.formatoExcel(0));
    }

    @ParameterizedTest
    @CsvSource({
        "0.180000,4,18 %,0 %",
        "0.1250,4,12.5 %,0.0 %",
        "0.127998,4,12.7998 %,0.0000 %",
        "0.10,4,10 %,0 %",
        "0,4,0 %,0 %",
        "1,4,100 %,0 %",
        "0.123456,3,12.346 %,0.000 %"
    })
    void el_porcentaje_lleva_solo_los_decimales_que_tiene(
            BigDecimal fraccion, int maximo, String impreso, String formato) {
        assertEquals(impreso, NumeroImpreso.porcentaje(fraccion, maximo));
        assertEquals(formato, NumeroImpreso.formatoPorcentaje(fraccion, maximo));
    }
}
