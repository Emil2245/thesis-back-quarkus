package ec.uce.propuestas.insumo.resource;

import ec.uce.propuestas.common.ProblemaException;
import jakarta.ws.rs.FormParam;
import java.io.IOException;
import java.nio.file.Files;
import org.jboss.resteasy.reactive.multipart.FileUpload;

/** Cuerpo multipart de la importación CSV (P-15). */
public class InsumoImportForm {

    @FormParam("archivo")
    public FileUpload archivo;

    @FormParam("tipo")
    public String tipo;

    /** Contenido del archivo; 400 si la petición no trae la parte {@code archivo}. */
    static byte[] leerArchivo(InsumoImportForm form) throws IOException {
        if (form == null || form.archivo == null) {
            throw ProblemaException.validacion("Archivo CSV requerido");
        }
        return Files.readAllBytes(form.archivo.uploadedFile());
    }
}
