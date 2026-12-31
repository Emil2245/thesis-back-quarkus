package ec.uce.propuestas.insumo.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

import ec.uce.propuestas.insumo.entity.TipoInsumo;
import org.junit.jupiter.api.Test;

/** Plan 053 — cuándo dos insumos son el mismo y cómo se deriva un código ocupado. */
class IdentidadInsumoTest {

    @Test
    void no_cuentan_mayusculas_tildes_ni_espacios() {
        assertEquals(material("Hormigón  f'c=210 ", "M3"), material("HORMIGON f'c=210", "m3"));
        // La misma tilde escrita como un carácter o como dos.
        assertEquals(material("Peón", "h"), material("Peo\u0301n", "h"));
        assertEquals(material("Cemento\u00A0gris", "kg"), material("cemento gris", "kg"));
    }

    @Test
    void cuentan_el_tipo_la_unidad_la_descripcion_y_la_ene() {
        IdentidadInsumo cemento = material("Cemento", "kg");
        assertNotEquals(cemento, new IdentidadInsumo(TipoInsumo.TRANSPORTE, "Cemento", "kg"));
        assertNotEquals(cemento, material("Cemento", "saco"));
        assertNotEquals(cemento, material("Cemento blanco", "kg"));
        assertNotEquals(material("Caña", "m"), material("Cana", "m"));
    }

    @Test
    void el_codigo_derivado_numera_sobre_la_raiz_y_cabe_en_la_columna() {
        assertEquals("EQ-0001 (2)", CodigoDerivado.derivar("EQ-0001", 2));
        assertEquals("EQ-0001 (3)", CodigoDerivado.derivar("EQ-0001 (2)", 3));
        assertEquals("EQ-0001", CodigoDerivado.raiz("EQ-0001 (12)"));
        assertEquals("EQ-0001", CodigoDerivado.raiz("EQ-0001"));
        assertEquals("x".repeat(45) + " (10)", CodigoDerivado.derivar("x".repeat(50), 10));
    }

    private static IdentidadInsumo material(String descripcion, String unidad) {
        return new IdentidadInsumo(TipoInsumo.MATERIAL, descripcion, unidad);
    }
}
