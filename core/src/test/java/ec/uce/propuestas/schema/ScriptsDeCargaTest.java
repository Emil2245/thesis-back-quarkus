package ec.uce.propuestas.schema;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Los scripts de carga salen con 0 solo si psql llegó a la última línea (plan 060). Aquí psql es un doble. */
class ScriptsDeCargaTest {

    private static final List<List<String>> SCRIPTS = List.of(
            List.of("scripts/cuentas-de-prueba.sh"),
            List.of("scripts/cuentas-de-prueba.sh", "--solo-admin"),
            List.of("scripts/cargar-catalogo.sh"),
            List.of("scripts/cargar-ejemplos.sh", "admin@uce.edu.ec"));

    @Test
    void solo_terminan_bien_si_llego_todo_el_envio() throws Exception {
        for (List<String> script : SCRIPTS) {
            assertEquals(0, ejecutar(script, "sed -n 's/^.echo //p'"), "completo: " + script);
            // psql sale con 0 cuando la entrada se acaba, aunque falte el COMMIT.
            assertNotEquals(0, ejecutar(script, "cat > /dev/null"), "sin confirmación: " + script);
            assertNotEquals(0, ejecutar(script, "head -c 200 > /dev/null"), "cortado: " + script);
            assertEquals(3, ejecutar(script, "cat > /dev/null; exit 3"), "error de SQL: " + script);
        }
    }

    @Test
    void solo_admin_llega_al_sql_como_parametro_de_la_sesion() throws Exception {
        String buscar = "grep -q \"^SET LOCAL cuentas.solo_admin = 'si';\" || exit 7; exit 8";
        assertEquals(7, ejecutar(List.of("scripts/cuentas-de-prueba.sh"), buscar));
        assertEquals(8, ejecutar(List.of("scripts/cuentas-de-prueba.sh", "--solo-admin"), buscar));
        assertEquals(
                2,
                new ProcessBuilder("bash", "scripts/cuentas-de-prueba.sh", "--solo-admin")
                        .redirectError(ProcessBuilder.Redirect.DISCARD)
                        .start()
                        .waitFor(),
                "falta psql");
        for (String mal : List.of("--soloadmin", "--solo-admin=si", "-h")) {
            assertEquals(2, ejecutar(List.of("scripts/cuentas-de-prueba.sh", mal), "exit 0"), mal);
        }
    }

    private static int ejecutar(List<String> script, String psql) throws Exception {
        List<String> orden = new ArrayList<>(List.of("bash"));
        orden.addAll(script);
        orden.addAll(List.of("sh", "-c", psql));
        ProcessBuilder p = new ProcessBuilder(orden)
                .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                .redirectError(ProcessBuilder.Redirect.DISCARD);
        p.environment().remove("SEED_ADMIN_PASSWORD");
        return p.start().waitFor();
    }
}
