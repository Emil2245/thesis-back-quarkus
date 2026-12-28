package ec.uce.propuestas.schema;

import static org.junit.jupiter.api.Assertions.assertEquals;

import ec.uce.propuestas.support.ProyectosSembrados;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import java.util.List;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;

/** {@code semillas/00-catalogo-apu.sql}: la base central y las plantillas de APU que antes traían las migraciones. */
@QuarkusTest
class CatalogoApuSeedIT {

    private static final String TODO = "SELECT to_jsonb(b)::text FROM base_insumos b UNION ALL "
            + "SELECT to_jsonb(i)::text FROM insumo i UNION ALL SELECT to_jsonb(p)::text FROM plantilla_apu p ORDER BY 1";

    @Inject
    DataSource ds;

    @Test
    void trae_93_insumos_y_12_plantillas_sin_precios_y_repetirlo_no_cambia_nada() {
        ProyectosSembrados base = ProyectosSembrados.vacia(ds);
        base.cargarCatalogo();

        assertEquals(
                List.of("CENTRAL|EQUIPO|11", "CENTRAL|MANO_OBRA|16", "CENTRAL|MATERIAL|66"),
                base.leer("SELECT concat_ws('|', b.tipo, i.tipo, count(*)) FROM insumo i "
                        + "JOIN base_insumos b ON b.id = i.base_id GROUP BY b.tipo, i.tipo ORDER BY 1"));
        assertEquals(
                List.of("12|12|12"),
                base.leer("SELECT concat_ws('|', count(*), count(*) FILTER (WHERE tipo = 'SISTEMA'), "
                        + "count(*) FILTER (WHERE usuario_id IS NULL)) FROM plantilla_apu"));

        String lineas = "FROM plantilla_apu p, jsonb_path_query(p.snapshot_secciones, '$.secciones[*].lineas[*]') l ";
        // Cada línea es herramienta menor o nombra un insumo del catálogo.
        assertEquals(
                List.of(),
                base.leer("SELECT p.nombre || l " + lineas + "WHERE l->'esHerramientaMenor' IS DISTINCT FROM 'true' "
                        + "AND NOT EXISTS (SELECT 1 FROM insumo i WHERE i.codigo = l->>'insumoCodigo')"));
        assertEquals(
                List.of(),
                base.leer("SELECT p.nombre || l " + lineas + "CROSS JOIN jsonb_each(l) c "
                        + "WHERE c.key ~* 'precio|costo|tarifa|insumoId|apuId' AND c.value <> 'null'"));

        // Lo que un administrador cambió o borró no vuelve.
        base.ejecutar("UPDATE insumo SET precio_unitario = 99 WHERE codigo = 'MO-001'");
        base.ejecutar("DELETE FROM plantilla_apu WHERE id = (SELECT min(id) FROM plantilla_apu)");
        List<String> antes = base.leer(TODO);
        base.cargarCatalogo();
        assertEquals(antes, base.leer(TODO));
    }
}
