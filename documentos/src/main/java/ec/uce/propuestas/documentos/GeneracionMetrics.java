package ec.uce.propuestas.documentos;

import ec.uce.propuestas.documentos.contract.ExportUploadV1;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import java.util.function.Supplier;

/** Tiempo de generación por documento, formato y resultado; las etiquetas nunca copian texto de la petición. */
@ApplicationScoped
class GeneracionMetrics {
    static final String TIMER = "documentos.generacion";
    private static final String DESCONOCIDO = "desconocido";

    @Inject
    MeterRegistry registry;

    <T> T medir(ExportUploadV1 request, Supplier<T> generacion) {
        Timer.Sample sample = Timer.start(registry);
        String resultado = "error";
        try {
            T documento = generacion.get();
            resultado = "ok";
            return documento;
        } finally {
            sample.stop(Timer.builder(TIMER)
                    .description("Tiempo de generación de documentos, sin la subida a S3")
                    .tag("documento", documento(request))
                    .tag("formato", formato(request))
                    .tag("resultado", resultado)
                    .register(registry));
        }
    }

    private static String documento(ExportUploadV1 request) {
        if (request.cronograma() != null) {
            return "cronograma";
        }
        if (request.specification() != null) {
            return "especificaciones";
        }
        return switch (request.projection().documento()) {
            case "presupuesto" -> "presupuesto";
            case "apus" -> "apus";
            case null, default -> DESCONOCIDO;
        };
    }

    private static String formato(ExportUploadV1 request) {
        if (request.specification() != null) {
            return "docx";
        }
        String formato = request.cronograma() != null
                ? request.cronograma().format()
                : request.projection().formato();
        return switch (formato) {
            case "xlsx" -> "xlsx";
            case "pdf" -> "pdf";
            case "mspdi" -> "mspdi";
            case null, default -> DESCONOCIDO;
        };
    }
}
