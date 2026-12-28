package ec.uce.propuestas.schema;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import org.junit.jupiter.api.Test;

/**
 * Los SQL de {@code semillas/} son los que da el generador con los datos de {@code semillas/datos/} (plan 060). Si
 * falla, ejecute {@code python3 scripts/genera_semillas.py generar}. Sin Python 3 en el equipo no se comprueba.
 */
class SemillasAlDiaTest {

    @Test
    void los_sql_salen_de_los_datos_versionados() throws Exception {
        Process p;
        try {
            p = new ProcessBuilder("python3", "scripts/genera_semillas.py", "generar", "--comprobar")
                    .redirectErrorStream(true)
                    .start();
        } catch (IOException e) {
            assumeTrue(false, "falta python3");
            return;
        }
        String salida = new String(p.getInputStream().readAllBytes());
        assertEquals(0, p.waitFor(), salida);
    }
}
