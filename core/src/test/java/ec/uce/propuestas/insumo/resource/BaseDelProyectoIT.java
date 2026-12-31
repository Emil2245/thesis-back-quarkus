package ec.uce.propuestas.insumo.resource;

import static org.junit.jupiter.api.Assertions.assertEquals;

import ec.uce.propuestas.support.ColaDeBloqueos;
import ec.uce.propuestas.support.ObraApi;
import ec.uce.propuestas.support.ProyectosSembrados;
import ec.uce.propuestas.usuario.auth.RecordingEnviadorCorreo;
import io.quarkus.test.junit.QuarkusTest;
import io.restassured.response.Response;
import jakarta.inject.Inject;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** H-11: cada proyecto tiene una sola base de insumos, que nace con él. */
@QuarkusTest
class BaseDelProyectoIT {

    @Inject
    DataSource ds;

    @Inject
    RecordingEnviadorCorreo mailbox;

    ProyectosSembrados base;
    ObraApi obra;

    @BeforeEach
    void crearObra() {
        base = ProyectosSembrados.vacia(ds);
        mailbox.clear();
        obra = ObraApi.nueva(mailbox, "base@ex.com");
    }

    @Test
    void nace_con_el_proyecto() {
        assertEquals(List.of("1"), basesDe(obra.proyectoId));
    }

    /** Las consultas que abre la pantalla a la vez, sobre un proyecto al que le falta la base. */
    @Test
    void dos_peticiones_simultaneas_usan_la_misma() throws Exception {
        base.ejecutar("DELETE FROM base_insumos");
        Callable<Response> insumos = () -> obra.req().get("/api/v1/proyectos/" + obra.proyectoId + "/insumos");
        try (ColaDeBloqueos cola = ColaDeBloqueos.retener(ds, "proyecto", obra.proyectoId)) {
            for (int i = 0; i < 3; i++) cola.encolar(insumos);
            assertEquals(
                    List.of(200, 200, 200),
                    cola.soltar().stream().map(Response::statusCode).toList());
        }
        assertEquals(List.of("1"), basesDe(obra.proyectoId));
    }

    @Test
    void la_copia_tiene_la_suya_aunque_al_original_le_falte() {
        base.ejecutar("DELETE FROM base_insumos");
        String copia = obra.req()
                .body(Map.of())
                .post("/api/v1/proyectos/" + obra.proyectoId + "/copias")
                .then()
                .statusCode(201)
                .extract()
                .path("proyecto.id");
        assertEquals(List.of("1"), basesDe(copia));
    }

    private List<String> basesDe(String proyecto) {
        return base.leer("SELECT count(*) FROM base_insumos b JOIN proyecto p ON p.id = b.proyecto_id "
                + "WHERE p.public_id = '" + proyecto + "'");
    }
}
