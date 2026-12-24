package ec.uce.propuestas.common;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import ec.uce.propuestas.documento.CronogramaExportPostResource;
import ec.uce.propuestas.documento.exportacion.ExportPostResource;
import ec.uce.propuestas.documento.exportacion.PrivateDownloadResource;
import ec.uce.propuestas.support.AuthSupport;
import ec.uce.propuestas.support.ProyectosSembrados;
import ec.uce.propuestas.usuario.UsuarioRepository;
import ec.uce.propuestas.usuario.auth.AuthResource;
import ec.uce.propuestas.usuario.auth.RecordingEnviadorCorreo;
import ec.uce.propuestas.usuario.auth.TokenService;
import io.quarkus.test.common.http.TestHTTPResource;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.vertx.http.Uncompressed;
import jakarta.inject.Inject;
import jakarta.ws.rs.HttpMethod;
import java.io.ByteArrayInputStream;
import java.lang.reflect.Method;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.zip.GZIPInputStream;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;

/** Plan 056: el JSON viaja comprimido si el cliente lo admite, salvo el que lleva tokens. */
@QuarkusTest
class CompresionRespuestasIT {

    @TestHTTPResource("/")
    URI raiz;

    @Inject
    DataSource ds;

    @Inject
    TokenService tokens;

    @Inject
    UsuarioRepository usuarios;

    @Inject
    RecordingEnviadorCorreo correos;

    /** No descomprime por su cuenta, a diferencia de RestAssured. */
    private final HttpClient cliente = HttpClient.newHttpClient();

    @Test
    void el_mayor_json_llega_comprimido_solo_si_el_cliente_lo_admite_y_es_el_mismo() throws Exception {
        ProyectosSembrados base = ProyectosSembrados.migrar(ds);
        var version = base.version(ProyectosSembrados.RECEP, 1);
        String cronograma = base.leer("SELECT public_id FROM cronograma WHERE presupuesto_id = " + version.id())
                .getFirst();
        String token = tokens.mintAccessToken(
                usuarios.findByEmail(ProyectosSembrados.ADMIN).orElseThrow());
        String ruta = "cronogramas/" + cronograma + "/vistas";

        HttpResponse<byte[]> normal = enviar(peticion(ruta).header("Authorization", "Bearer " + token));
        HttpResponse<byte[]> comprimida = enviar(peticion(ruta)
                .header("Authorization", "Bearer " + token)
                .header("Accept-Encoding", "gzip, deflate, br"));

        assertEquals(200, normal.statusCode());
        assertSinComprimir(normal);
        assertEquals("gzip", comprimida.headers().firstValue("Content-Encoding").orElse(""));
        assertTrue(normal.body().length > 1_000_000, "bytes: " + normal.body().length);
        assertTrue(comprimida.body().length < normal.body().length / 5, "bytes: " + comprimida.body().length);
        try (var gzip = new GZIPInputStream(new ByteArrayInputStream(comprimida.body()))) {
            assertArrayEquals(normal.body(), gzip.readAllBytes());
        }
    }

    @Test
    void auth_nunca_se_comprime() throws Exception {
        String correo = "compresion-" + System.nanoTime() + "@example.com";
        AuthSupport.registrarConToken(correos, correo);

        for (String clave : List.of("Pass1234", "Otra1234")) {
            String cuerpo = "{\"email\":\"" + correo + "\",\"password\":\"" + clave + "\",\"recordarSesion\":false}";
            HttpResponse<byte[]> r = enviar(peticion("auth/login")
                    .header("Accept-Encoding", "gzip")
                    .header("Content-Type", "application/json")
                    .POST(BodyPublishers.ofString(cuerpo)));

            assertEquals(clave.equals("Pass1234") ? 200 : 401, r.statusCode());
            assertSinComprimir(r);
            assertEquals(
                    r.statusCode() == 200,
                    new String(r.body(), StandardCharsets.UTF_8).contains("accessToken"),
                    "el cuerpo debe leerse tal cual");
        }
    }

    /** Un método nuevo en estas clases también debe llevar {@link Uncompressed}. */
    @Test
    void ninguna_respuesta_con_tokens_ni_archivos_se_comprime() {
        for (Class<?> recurso : List.of(
                AuthResource.class,
                ExportPostResource.class,
                CronogramaExportPostResource.class,
                PrivateDownloadResource.class)) {
            List<Method> rutas = Arrays.stream(recurso.getDeclaredMethods())
                    .filter(m -> Arrays.stream(m.getAnnotations())
                            .anyMatch(a -> a.annotationType().isAnnotationPresent(HttpMethod.class)))
                    .toList();
            assertFalse(rutas.isEmpty(), recurso.getSimpleName());
            for (Method m : rutas) assertTrue(m.isAnnotationPresent(Uncompressed.class), m.toString());
        }
    }

    private HttpRequest.Builder peticion(String ruta) {
        return HttpRequest.newBuilder(raiz.resolve("/api/v1/" + ruta)).version(HttpClient.Version.HTTP_1_1);
    }

    private HttpResponse<byte[]> enviar(HttpRequest.Builder peticion) throws Exception {
        return cliente.send(peticion.build(), BodyHandlers.ofByteArray());
    }

    private static void assertSinComprimir(HttpResponse<?> r) {
        String codificacion = r.headers().firstValue("Content-Encoding").orElse("identity");
        assertEquals("identity", codificacion);
    }
}
