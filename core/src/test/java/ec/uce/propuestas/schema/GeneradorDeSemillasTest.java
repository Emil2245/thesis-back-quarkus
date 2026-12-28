package ec.uce.propuestas.schema;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import ec.uce.propuestas.support.CopiaDelGenerador;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Un dato mal escrito en {@code semillas/datos/} detiene el generador, y el error dice dónde está (plan 060). */
class GeneradorDeSemillasTest {

    private static final String TULCAN = "datos/01-cmt-2023/";
    private static final String MAESTRO =
            "1,MO-001,MANO_OBRA,Maestro mayor en ejecución de  obras civiles  (EO C1),h,4.75";
    private static final String HERRAMIENTA = "\n1,1,1,,,0,,0.22,Herramienta Menor 5%MO,\n";

    @TempDir
    Path carpeta;

    CopiaDelGenerador copia;

    @BeforeEach
    void copiar() throws Exception {
        copia = CopiaDelGenerador.en(carpeta);
    }

    /** Archivo, texto correcto, texto estropeado y lo que debe decir el error. */
    private record Caso(String archivo, String antes, String despues, String error) {}

    private static Caso insumo(String antes, String despues, String error) {
        return new Caso("insumos.csv", MAESTRO, MAESTRO.replace(antes, despues), "01-cmt-2023/insumos.csv, " + error);
    }

    private static final List<Caso> CASOS = List.of(
            insumo("4.75", "", "fila 2, columna precio: está vacía"),
            insumo("4.75", "0", "fila 2: el precio 0 no es mayor que 0"),
            insumo("4.75", "-4.75", "fila 2: el precio -4.75 no es mayor que 0"),
            insumo("4.75", "\"4,75\"", "fila 2, columna precio: «4,75» no es un número"),
            insumo("4.75", "TRUE", "fila 2, columna precio: «TRUE» no es un número"),
            insumo("4.75", "4,75", "fila 2: tiene celdas de más o de menos"),
            insumo("MANO_OBRA", "MANO DE OBRA", "fila 2: el tipo «MANO DE OBRA» no es"),
            insumo(",h,", ",u,", "fila 2: la unidad de MANO_OBRA es h, no «u»"),
            new Caso(
                    "insumos.csv",
                    "MO-001,MANO_OBRA,M",
                    "MO-001,MANO_OBRA,\"M",
                    "insumos.csv, desde la fila 2: el CSV no se puede leer"),
            insumo("ejecución", "ejecucio\u0301n", "fila 2, columna descripcion: «Maestro mayor en ejecucio\u0301n"),
            insumo("civiles", "$catalogo$", "fila 2, columna descripcion: «Maestro mayor en ejecución de  obras $cat"),
            insumo("MO-001,", "MO-001 ,", "fila 2, columna codigo: «MO-001 » empieza o termina con espacios"),
            insumo("MO-001", "MO-002", "fila 3: repite codigo MO-002, que ya está en 01-cmt-2023/insumos.csv, fila 2"),
            insumo("1,MO", "2,MO", "fila 3: repite n 2"),
            new Caso("insumos.csv", "\n2,MO-002,", "\n900,MO-002,", "insumos.csv: faltan los números [2, 622,"),
            new Caso("apus.csv", "\n1,1,501BM6,", "\n1,7,501BM6,", "apus.csv, fila 2: no existe la versión 7"),
            new Caso("filas.csv", "\n1,2,1,MO-001,", "\n9999,2,1,MO-001,", "filas.csv, fila 3: no existe el APU 9999"),
            new Caso(
                    "filas.csv", "\n1,2,1,MO-001,", "\n1,2,1,MO-999,", "filas.csv, fila 3: no existe el insumo MO-999"),
            new Caso("filas.csv", "\n1,2,1,MO-001,", "\n1,3,1,MO-001,", "MO-001 es MANO_OBRA y está en otra sección"),
            new Caso(
                    "filas.csv",
                    HERRAMIENTA,
                    HERRAMIENTA.replace("MO,\n", "MO,3\n"),
                    "filas.csv, fila 2: la herramienta menor no lleva precio"),
            new Caso(
                    "capitulos.csv",
                    "\n1,1,,",
                    "\n1,1,999,",
                    "capitulos.csv, fila 2: no existe el capítulo padre 999"));

    @Test
    void un_dato_mal_escrito_dice_archivo_fila_y_motivo() throws Exception {
        for (Caso c : CASOS) {
            String archivo = TULCAN + c.archivo();
            String original = Files.readString(copia.semillas().resolve(archivo));
            copia.cambiar(archivo, c.antes(), c.despues());
            String error = copia.generar();
            assertTrue(error.contains(c.error()), c + "\n" + error);
            assertFalse(error.contains("Traceback"), error);
            copia.escribir(archivo, original);
        }
        assertEquals("", copia.generar());
    }

    @Test
    void una_correccion_de_escritura_debe_nombrar_un_dato_que_exista() throws Exception {
        String peon = "insumo,COTO-CSB-TU-2025-001: MO-002,descripcion,Peón (EO E2),Peón de obra (EO E2),p. 1";
        record Correccion(String antes, String despues, String error) {}
        for (Correccion c : List.of(
                new Correccion("COTO-CSB-TU-2025-001", "COTO-CSB-2025", "no existe el proceso «COTO-CSB-2025»"),
                new Correccion("insumo,", "insumos,", "la tabla «insumos» no es insumo ni apu"),
                new Correccion("MO-002", "MO-999", "COTO-CSB-TU-2025-001 no tiene el insumo «MO-999»"),
                new Correccion("descripcion", "precio", "no se corrige «precio»"),
                new Correccion("Peón (EO E2),", "Peon,", "el valor actual es «Peón (EO E2)», no «Peon»"))) {
            copia.escribir("datos/ortografia.csv", cabecera() + peon.replace(c.antes(), c.despues()) + "\n");
            String error = copia.generar();
            assertTrue(error.contains("datos/ortografia.csv, fila 2: " + c.error()), error);
        }

        copia.escribir("datos/ortografia.csv", cabecera() + peon + "\n");
        assertEquals("", copia.generar());
        String corregido = "(2,'MO-002','MANO_OBRA','Peón de obra (EO E2)','h',4.23)";
        assertTrue(sql("catalogo/01-cmt-2023.sql").contains(corregido));
        assertFalse(sql("ejemplos/01-cmt-2023.sql").contains(corregido), "el ejemplo no se corrige");
    }

    @Test
    void la_biblioteca_sale_de_los_apu_publicados() throws Exception {
        String plantillas = sql("catalogo/04-plantillas-apu.sql");
        // Un APU sin herramienta menor lo dice, y uno con la suya lleva su porcentaje.
        assertTrue(plantilla(plantillas, "501772").contains("'{\"sinHerramientaMenor\":true,\"origen\":"));
        assertTrue(plantilla(plantillas, "501BD7")
                .contains("{\"esHerramientaMenor\":true,\"porcentajeHerramientaMenor\":\"0.01\"}"));
        // En cubiertas, el APU 7 trae la herramienta menor escrita como equipo.
        String estuco = plantillas
                .lines()
                .filter(l -> l.contains("\"LICO-UPEC-2026-004\",\"apu\":\"7\""))
                .findFirst()
                .orElseThrow();
        assertTrue(estuco.contains("\"porcentajeHerramientaMenor\":\"0.014679\""), estuco);
        assertEquals(1, estuco.split("esHerramientaMenor").length - 1);
        assertFalse(estuco.contains("EQ-0005"));
        // De un APU repetido entra el primero.
        assertTrue(plantillas.contains("\"apu\":\"500C29\""));
        assertFalse(plantillas.contains("\"apu\":\"500C29-B\""));
    }

    @Test
    void lo_que_no_entra_en_la_biblioteca_debe_existir_y_lo_que_entra_tener_sus_insumos() throws Exception {
        String original = Files.readString(copia.semillas().resolve("datos/fuentes.json"));
        record Cambio(String antes, String despues, String error) {}
        for (Cambio c : List.of(
                new Cambio("\"82\":", "\"9999\":", "se excluyen los APU 9999, que no existen"),
                new Cambio("\"82\":", "\"300\":", "el APU 300 ya no entra; repite otro"),
                new Cambio(
                        "\"293\": \"El documento no imprime todos sus materiales\",",
                        "",
                        "la biblioteca usa el insumo MAT-0329, que no está en la base central"),
                new Cambio("\"insumo\": \"EQ-0005\"", "\"insumo\": \"EQ-0004\"", "el APU 7 no usa EQ-0004"))) {
            copia.escribir("datos/fuentes.json", original);
            copia.cambiar("datos/fuentes.json", c.antes(), c.despues());
            String error = copia.generar();
            assertTrue(error.contains(c.error()), error);
        }
    }

    private static String plantilla(String sql, String apu) {
        return sql.lines()
                .filter(l -> l.contains("\"apu\":\"" + apu + "\""))
                .findFirst()
                .orElseThrow();
    }

    /** Lo que hace «extraer» con los números: el identificador de un insumo central sale de ellos. */
    @Test
    void un_insumo_conserva_su_numero_y_el_de_uno_retirado_no_se_reutiliza() throws Exception {
        assertEquals(
                "",
                copia.python(
                        "-c",
                        "import sys; sys.path.insert(0, 'scripts'); from genera_semillas import numerar_insumos as n\n"
                                + "assert n(['A', 'B', 'C'], {}, {}) == ({'A': 1, 'B': 2, 'C': 3}, {})\n"
                                + "assert n(['C', 'D', 'A'], {'A': 1, 'B': 2, 'C': 3}, {}) == "
                                + "({'C': 3, 'D': 4, 'A': 1}, {'B': 2})\n"
                                + "assert n(['A', 'E'], {'A': 1}, {'B': 2, 'C': 3}) == "
                                + "({'A': 1, 'E': 4}, {'B': 2, 'C': 3})\n"
                                + "assert n(['A', 'B'], {'A': 1}, {'B': 2}) == ({'A': 1, 'B': 2}, {})\n"));
    }

    private static String cabecera() {
        return "tabla,clave,campo,valor_actual,valor_correcto,fuente\n";
    }

    private String sql(String archivo) throws Exception {
        return Files.readString(copia.semillas().resolve(archivo));
    }
}
