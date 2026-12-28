package ec.uce.propuestas.schema;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

import ec.uce.propuestas.support.ProyectosSembrados;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;

/**
 * Composición de los 298 APU de Tulcán en {@code semillas/}: lo que no se ve en los importes, que comprueba
 * {@link TulcanRecalculoCompletoIT}.
 */
@QuarkusTest
class CentroMedicoTulcanSeedIT {

    private static final String APUS = "FROM apu a JOIN presupuesto p ON p.id = a.presupuesto_id "
            + "JOIN proyecto y ON y.id = p.proyecto_id WHERE y.codigo = 'CMT-2023'";
    private static final String FILAS = "FROM apu_detalle d JOIN apu_seccion s ON s.id = d.seccion_id "
            + "JOIN apu a ON a.id = s.apu_id LEFT JOIN insumo i ON i.id = d.insumo_id "
            + "JOIN presupuesto p ON p.id = a.presupuesto_id JOIN proyecto y ON y.id = p.proyecto_id "
            + "WHERE y.codigo = 'CMT-2023'";

    @Inject
    DataSource ds;

    ProyectosSembrados base;

    @Test
    void los_298_apu_conservan_la_composicion_publicada() {
        base = ProyectosSembrados.conTulcan(ds);

        assertEquals("298", uno("count(*) " + APUS));
        assertEquals("298", uno("count(*) " + APUS + " AND a.porcentaje_indirecto IS NOT NULL"));
        assertEquals("t", uno("ci_individual_habilitado FROM parametros_proyecto"));
        assertEquals("6", uno("count(*) " + APUS + " AND a.codigo LIKE '%-B'"), "códigos repetidos en el presupuesto");
        assertEquals("0", uno("count(*) " + FILAS + " AND d.descripcion LIKE '%PROVISIONAL%'"));
        assertEquals(
                "500ATC=0.0800|500BP2=0.1600|500C7C=0.0100|501BB9=0.0100|501BD7=0.0100|501BMK=0.0100|501BXR=0.0100",
                uno(
                        "string_agg(a.codigo || '=' || a.porcentaje_herramienta_menor::numeric(5,4), '|' ORDER BY a.codigo) "
                                + APUS),
                "herramienta menor propia, como la publicó la entidad");

        // Cuatro secciones distintas y al menos una fila en cada APU.
        assertEquals(
                "298",
                uno("count(*) " + APUS + " AND (SELECT count(*) || '|' || count(DISTINCT s.tipo) FROM apu_seccion s "
                        + "WHERE s.apu_id = a.id) = '4|4' AND EXISTS (SELECT 1 FROM apu_detalle d "
                        + "JOIN apu_seccion s ON s.id = d.seccion_id WHERE s.apu_id = a.id)"));

        // Solo la herramienta menor va sin insumo; las demás filas usan la base del propio proyecto.
        assertNotEquals("0", uno("count(*) " + FILAS + " AND d.es_herramienta_menor"));
        assertEquals("0", uno("count(*) " + FILAS + " AND d.es_herramienta_menor <> (d.insumo_id IS NULL)"));
        assertEquals(
                "0",
                uno("count(*) " + FILAS + " AND i.base_id <> (SELECT id FROM base_insumos WHERE proyecto_id = y.id)"));

        // Cada rubro tiene su APU y su mismo precio.
        assertEquals(
                "298|298",
                uno("count(DISTINCT a.id) || '|' || count(*) FILTER (WHERE a.precio_unitario = r.precio_unitario) "
                        + "FROM rubro r JOIN apu a ON a.id = r.apu_id"));
    }

    private String uno(String seleccion) {
        return base.leer("SELECT " + seleccion).getFirst();
    }
}
