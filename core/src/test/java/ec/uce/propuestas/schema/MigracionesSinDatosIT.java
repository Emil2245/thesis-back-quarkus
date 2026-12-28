package ec.uce.propuestas.schema;

import static org.junit.jupiter.api.Assertions.assertEquals;

import ec.uce.propuestas.support.ProyectosSembrados;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;

/**
 * Las migraciones crean el esquema y los datos mínimos de arranque, nunca cuentas, proyectos, insumos ni plantillas
 * (plan 059): eso se carga con {@code scripts/}. Si esta prueba falla, la fila nueva va en {@code semillas/} o en
 * {@code scripts/cuentas-de-prueba.sql}, no en la lista de aquí.
 */
@QuarkusTest
class MigracionesSinDatosIT {

    @Inject
    DataSource ds;

    @Test
    void una_base_recien_migrada_solo_tiene_los_datos_de_arranque() {
        ProyectosSembrados base = ProyectosSembrados.vacia(ds);

        Map<String, String> conFilas = new TreeMap<>();
        for (String tabla : base.leer("SELECT table_name FROM information_schema.tables WHERE table_schema = 'public' "
                + "AND table_type = 'BASE TABLE' AND table_name <> 'flyway_schema_history'")) {
            String filas = base.leer("SELECT count(*) FROM " + tabla).getFirst();
            if (!filas.equals("0")) conFilas.put(tabla, filas);
        }

        assertEquals(Map.of("unidad_catalogo", "11", "parametros_sistema", "1", "valor_referencia", "4"), conFilas);
        // Rangos por defecto que admite el asistente para herramienta menor e indirectos.
        assertEquals(
                List.of("1|0.2000|1.0000"),
                base.leer("SELECT concat_ws('|', id, rango_hm_max, rango_ci_max) FROM parametros_sistema"));
    }
}
