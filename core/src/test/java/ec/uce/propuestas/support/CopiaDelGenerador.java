package ec.uce.propuestas.support;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/** Una copia de {@code scripts/genera_semillas.py} y de sus datos, para estropearlos sin tocar los del repositorio. */
public record CopiaDelGenerador(Path raiz) {

    public static CopiaDelGenerador en(Path carpeta) throws IOException {
        for (String origen : List.of("scripts/genera_semillas.py", "semillas")) {
            try (var rutas = Files.walk(Path.of(origen))) {
                for (Path r : rutas.toList()) {
                    Path destino = carpeta.resolve(r.toString());
                    Files.createDirectories(Files.isDirectory(r) ? destino : destino.getParent());
                    if (!Files.isDirectory(r)) Files.copy(r, destino);
                }
            }
        }
        return new CopiaDelGenerador(carpeta);
    }

    public Path semillas() {
        return raiz.resolve("semillas");
    }

    public void escribir(String archivo, String texto) throws IOException {
        Files.writeString(semillas().resolve(archivo), texto);
    }

    /** Cambia un texto que debe estar una sola vez. */
    public void cambiar(String archivo, String antes, String despues) throws IOException {
        String texto = Files.readString(semillas().resolve(archivo));
        assertEquals(2, texto.split(java.util.regex.Pattern.quote(antes), -1).length, antes);
        escribir(archivo, texto.replace(antes, despues));
    }

    /** Genera los SQL. Devuelve el error, o vacío si terminó bien. */
    public String generar() throws Exception {
        return python("scripts/genera_semillas.py", "generar");
    }

    /** Ejecuta Python en la copia. Devuelve lo que escribió por la salida de error. Sin Python 3 no se comprueba. */
    public String python(String... argumentos) throws Exception {
        Path errores = raiz.resolve("errores.txt");
        var orden = new java.util.ArrayList<>(List.of("python3"));
        orden.addAll(List.of(argumentos));
        Process p;
        try {
            p = new ProcessBuilder(orden)
                    .directory(raiz.toFile())
                    .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                    .redirectError(errores.toFile())
                    .start();
        } catch (IOException e) {
            assumeTrue(false, "falta python3");
            return null;
        }
        int estado = p.waitFor();
        String error = Files.readString(errores);
        assertEquals(estado == 0, error.isEmpty(), error);
        return error;
    }
}
