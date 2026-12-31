package ec.uce.propuestas.insumo.service.importacion;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import ec.uce.propuestas.insumo.entity.TipoInsumo;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;

class CsvInsumoParserTest {

    private static List<FilaInsumo> parse(String csv) {
        return CsvInsumoParser.parse(csv.getBytes(StandardCharsets.UTF_8));
    }

    @Test
    void archivo_viejo_de_4_columnas_sigue_importando_como_material() {
        List<FilaInsumo> f = parse("codigo,descripcion,unidad,precio\nM-1,Cemento,kg,12.50\n");
        assertEquals(1, f.size());
        assertTrue(f.get(0).valida());
        assertEquals(TipoInsumo.MATERIAL, f.get(0).tipo());
        assertEquals("kg", f.get(0).unidad());
        assertEquals(new BigDecimal("12.50"), f.get(0).precioUnitario());
    }

    @Test
    void cinco_columnas_en_orden_mezclado_con_los_cuatro_tipos() {
        List<FilaInsumo> f = parse("precio,tipo,codigo,unidad,descripcion\n"
                + "1.5,MATERIAL,M-1,kg,Cemento\n"
                + "3.2,mo,MO-1,,Peón\n"
                + "10,Mano de obra,MO-2,h,Albañil\n"
                + "25,EQ,EQ-1,h,Mezcladora\n"
                + "0.8,TRANSPORTE,TR-1,m3,Volqueta\n");
        assertTrue(f.stream().allMatch(FilaInsumo::valida));
        assertEquals(
                List.of(
                        TipoInsumo.MATERIAL,
                        TipoInsumo.MANO_OBRA,
                        TipoInsumo.MANO_OBRA,
                        TipoInsumo.EQUIPO,
                        TipoInsumo.TRANSPORTE),
                f.stream().map(FilaInsumo::tipo).toList());
        assertEquals("h", f.get(1).unidad());
        assertEquals("Peón", f.get(1).descripcion());
        assertEquals(new BigDecimal("0.8"), f.get(4).precioUnitario());
    }

    @Test
    void celda_tipo_en_blanco_es_material() {
        List<FilaInsumo> f = parse("codigo,descripcion,tipo,unidad,precio\nM-1,Arena,,m3,5\n");
        assertEquals(TipoInsumo.MATERIAL, f.get(0).tipo());
    }

    @Test
    void tipo_invalido_es_error_de_fila() {
        FilaInsumo f = parse("codigo,descripcion,tipo,unidad,precio\nX-1,Algo,HERRAMIENTA,u,5\n")
                .get(0);
        assertFalse(f.valida());
        assertEquals("tipo", f.errorCampo());
    }

    @Test
    void mano_de_obra_sin_unidad_usa_h() {
        FilaInsumo f = parse("codigo,descripcion,tipo,unidad,precio\nMO-1,Peón,MANO_OBRA,,3\n")
                .get(0);
        assertTrue(f.valida());
        assertEquals("h", f.unidad());
    }

    @Test
    void equipo_con_unidad_m3_es_error() {
        FilaInsumo f = parse("codigo,descripcion,tipo,unidad,precio\nEQ-1,Grúa,EQUIPO,m3,3\n")
                .get(0);
        assertFalse(f.valida());
        assertEquals("unidad", f.errorCampo());
    }

    @Test
    void material_sin_unidad_es_error() {
        FilaInsumo f = parse("codigo,descripcion,unidad,precio\nM-1,Arena,,5\n").get(0);
        assertFalse(f.valida());
        assertEquals("unidad", f.errorCampo());
    }

    @Test
    void falta_columna_requerida_lanza() {
        assertThrows(IllegalArgumentException.class, () -> parse("codigo,descripcion,unidad\nM-1,Arena,m3\n"));
    }

    @Test
    void codigo_duplicado_y_precio_invalido_son_errores_de_fila() {
        List<FilaInsumo> f =
                parse("codigo,descripcion,unidad,precio\nM-1,A,kg,1\nM-1,B,kg,1\nM-2,C,kg,abc\nM-3,D,kg,0\n");
        assertTrue(f.get(0).valida());
        assertEquals("codigo", f.get(1).errorCampo());
        assertEquals("precio", f.get(2).errorCampo());
        assertEquals("precio", f.get(3).errorCampo());
    }

    @Test
    void punto_y_coma_con_coma_decimal() {
        List<FilaInsumo> f = parse("codigo;descripcion;unidad;precio\n"
                + "M-1;Cemento, gris;kg;12,50\n"
                + "M-2;Arena;m3;0,125\n"
                + "M-3;Ripio;m3;12.50\n"
                + "M-4;Agua;m3;3\n"
                + "M-5;Grava;m3;1234,5\n"
                + "M-6;Cal;kg;1234.567\n"
                + "M-7;Yeso;kg;0.125\n");
        assertTrue(f.stream().allMatch(FilaInsumo::valida), f.toString());
        assertEquals("Cemento, gris", f.getFirst().descripcion());
        assertEquals(
                List.of("12.50", "0.125", "12.50", "3", "1234.5", "1234.567", "0.125"),
                f.stream().map(x -> x.precioUnitario().toPlainString()).toList());
    }

    @Test
    void con_punto_y_coma_un_precio_que_podria_llevar_miles_es_error_de_fila() {
        List<FilaInsumo> f = parse(
                "codigo;descripcion;unidad;precio\n"
                        + "M-1;A;kg;1.234\nM-2;B;kg;1.234,50\nM-3;C;kg;1,234.50\nM-4;D;kg;1.234.567\nM-5;E;kg;1,2,3\nM-6;F;kg;5\n");
        assertEquals(
                List.of("precio", "precio", "precio", "precio", "precio"),
                f.stream().limit(5).map(FilaInsumo::errorCampo).toList());
        assertTrue(f.get(0).errorMensaje().startsWith("Precio ambiguo"));
        assertEquals("Precio no es un número válido", f.get(4).errorMensaje());
        assertTrue(f.get(5).valida());
    }

    /** Con coma como separador nada cambia: la coma decimal, entre comillas, sigue siendo un error. */
    @Test
    void con_coma_el_precio_solo_admite_punto_decimal() {
        List<FilaInsumo> f = parse("codigo,descripcion,unidad,precio\nM-1,A;B,kg,\"12,50\"\nM-2,C,kg,1.234\n");
        assertEquals("precio", f.get(0).errorCampo());
        assertEquals(new BigDecimal("1.234"), f.get(1).precioUnitario());
    }

    /** Así lo guarda Excel como «CSV UTF-8» cuando una cabecera va entre comillas. */
    @Test
    void la_marca_inicial_no_estorba_con_la_cabecera_entre_comillas() {
        for (String s : List.of(",", ";")) {
            FilaInsumo f = parse(String.join(
                                    s, "\uFEFF\"codigo\"", "\"descripcion, larga\"", "descripcion", "unidad", "precio")
                            + "\r\n" + String.join(s, "M-1", "x", "Cemento", "kg", "5") + "\r\n")
                    .getFirst();
            assertTrue(f.valida());
            assertEquals("Cemento", f.descripcion());
        }
        assertEquals(
                "M-1",
                parse("\uFEFFcodigo,descripcion,unidad,precio\nM-1,A,kg,1\n")
                        .getFirst()
                        .codigo());
    }
}
