package ec.uce.propuestas.insumo.resource;

import static org.junit.jupiter.api.Assertions.assertEquals;

import ec.uce.propuestas.support.CuentasDePrueba;
import ec.uce.propuestas.support.ObraApi;
import ec.uce.propuestas.support.ProyectosSembrados;
import ec.uce.propuestas.usuario.auth.RecordingEnviadorCorreo;
import io.quarkus.test.junit.QuarkusTest;
import io.restassured.response.Response;
import jakarta.inject.Inject;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Plan 062: un administrador borra el insumo central mientras alguien lo trae a su proyecto. Entra sin enlace. */
@QuarkusTest
class CentralBorradoALaVezIT {

    private static final String MARTILLO = "0192f6c4-7c8a-7abc-8102-020000000001";

    @Inject
    DataSource ds;

    @Inject
    RecordingEnviadorCorreo mailbox;

    ProyectosSembrados base;
    ObraApi obra;
    String plantilla;

    @BeforeEach
    void cargar() {
        base = ProyectosSembrados.vacia(ds);
        CuentasDePrueba.crear(ds);
        base.cargarCatalogo();
        obra = ObraApi.nueva(mailbox, "borrado-" + System.nanoTime() + "@ex.com");
        plantilla = base.leer(
                        "SELECT public_id FROM plantilla_apu WHERE nombre = 'Picado y retiro de masillado existente'")
                .getFirst();
    }

    @Test
    void al_elegirlo_para_una_fila() throws Exception {
        String apu = obra.apu("A1");
        entraSinEnlace(() -> obra.req()
                .body(Map.of(
                        "seccionTipo",
                        "EQUIPO",
                        "insumoId",
                        UUID.fromString(MARTILLO),
                        "cantidad",
                        1,
                        "rendimiento",
                        1))
                .post("/api/v1/apus/" + apu + "/detalles"));
    }

    @Test
    void al_crear_un_apu_desde_una_plantilla() throws Exception {
        entraSinEnlace(() -> obra.req()
                .body(Map.of("descripcion", "Picado", "unidad", "m2", "plantillaId", plantilla))
                .post("/api/v1/presupuestos/" + obra.presupuestoId + "/apus"));
    }

    @Test
    void al_agregar_varias_plantillas() throws Exception {
        obra.capitulo("Obra");
        entraSinEnlace(() -> obra.req()
                .body(Map.of("plantillaIds", List.of(plantilla)))
                .post("/api/v1/presupuestos/" + obra.presupuestoId + "/rubros/desde-plantillas"));
    }

    private void entraSinEnlace(Callable<Response> peticion) throws Exception {
        base.mientrasSeBorra("insumo WHERE public_id = '" + MARTILLO + "'", peticion)
                .then()
                .statusCode(201);
        assertEquals(
                List.of("EQ-0001|Martillo neumático|4.850000|false"),
                base.leer("SELECT concat_ws('|', i.codigo, i.descripcion, i.precio_unitario, "
                        + "(i.insumo_central_id IS NOT NULL)::text) FROM insumo i JOIN base_insumos b ON b.id = i.base_id "
                        + "JOIN proyecto p ON p.id = b.proyecto_id WHERE i.tipo = 'EQUIPO' AND p.public_id = '"
                        + obra.proyectoId + "'"));
    }
}
