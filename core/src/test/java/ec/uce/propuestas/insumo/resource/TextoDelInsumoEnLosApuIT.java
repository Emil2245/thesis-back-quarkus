package ec.uce.propuestas.insumo.resource;

import static org.junit.jupiter.api.Assertions.assertEquals;

import ec.uce.propuestas.support.ObraApi;
import ec.uce.propuestas.support.ProyectosSembrados;
import ec.uce.propuestas.usuario.auth.RecordingEnviadorCorreo;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import java.util.List;
import java.util.Map;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** H-19: las filas de APU llevan la descripción y la unidad que el insumo tiene ahora. */
@QuarkusTest
class TextoDelInsumoEnLosApuIT {

    @Inject
    DataSource ds;

    @Inject
    RecordingEnviadorCorreo mailbox;

    ProyectosSembrados base;
    ObraApi obra;
    String cemento;

    /** Un APU con cemento, arena, un albañil y su herramienta menor, en dos versiones. */
    @BeforeEach
    void crearObra() {
        base = ProyectosSembrados.vacia(ds);
        mailbox.clear();
        obra = ObraApi.nueva(mailbox, "texto@ex.com");
        String apu = obra.apu("A-1");
        cemento = obra.insumo("CEM", "MATERIAL", "8.50");
        obra.fila(apu, "MANO_OBRA", obra.insumo("ALB", "MANO_OBRA", "4.05"), "1", "0.5");
        obra.fila(apu, "MATERIAL", cemento, "2", null);
        obra.fila(apu, "MATERIAL", obra.insumo("ARE", "MATERIAL", "12"), "0.05", null);
        obra.rubro(obra.capitulo("Obra"), apu, "10");
        obra.duplicarVersion();
    }

    @Test
    void editar_el_insumo_cambia_sus_filas_en_todas_las_versiones_y_ningun_importe() {
        List<String> importes = importes();
        List<String> otras = filas("codigo IS DISTINCT FROM 'CEM'");
        assertEquals(6, otras.size());
        assertEquals(List.of("Insumo CEM|kg", "Insumo CEM|kg"), filas("codigo = 'CEM'"));

        editar("Cemento tipo GU", "saco");

        assertEquals(List.of("Cemento tipo GU|saco", "Cemento tipo GU|saco"), filas("codigo = 'CEM'"));
        assertEquals(otras, filas("codigo IS DISTINCT FROM 'CEM'"));
        assertEquals(importes, importes());
    }

    @Test
    void importar_un_csv_tambien() {
        List<String> importes = importes();
        var r = obra.importarInsumos("codigo,tipo,descripcion,unidad,precio\nCEM,MATERIAL,Cemento tipo GU,saco,8.50\n"
                + "ALB,MANO_OBRA,Albañil,h,4.05\n");
        r.then().statusCode(200);
        assertEquals(2, r.<Integer>path("actualizados"));

        assertEquals(List.of("Cemento tipo GU|saco", "Cemento tipo GU|saco"), filas("codigo = 'CEM'"));
        assertEquals(List.of("Albañil|h", "Albañil|h"), filas("codigo = 'ALB'"));
        assertEquals(importes, importes());
    }

    /** El insumo del proyecto es una copia: la base personal de la que vino sigue su camino. */
    @Test
    void editar_el_de_una_base_personal_no_toca_los_apu() {
        String personal = obra.req()
                .body(Map.of("nombre", "Mis precios"))
                .post("/api/v1/bases-personales")
                .then()
                .statusCode(201)
                .extract()
                .path("id");
        String ruta = "/api/v1/bases-personales/" + personal + "/insumos";
        String cal = obra.req()
                .body(Map.of(
                        "codigo", "CAL", "tipo", "MATERIAL", "descripcion", "Cal", "unidad", "kg", "precioUnitario", 1))
                .post(ruta)
                .then()
                .statusCode(201)
                .extract()
                .path("id");
        obra.fila(obra.apu("A-2"), "MATERIAL", cal, "1", null);

        obra.req()
                .body(Map.of("descripcion", "Cal hidratada", "unidad", "saco", "precioUnitario", 1))
                .put(ruta + "/" + cal)
                .then()
                .statusCode(200);

        assertEquals(List.of("Cal|kg"), filas("codigo = 'CAL'"));
    }

    private void editar(String descripcion, String unidad) {
        obra.req()
                .body(Map.of("descripcion", descripcion, "unidad", unidad, "precioUnitario", "8.50"))
                .put("/api/v1/proyectos/" + obra.proyectoId + "/insumos/" + cemento)
                .then()
                .statusCode(200);
    }

    private List<String> filas(String cuales) {
        return base.leer("SELECT concat_ws('|', d.descripcion, d.unidad) FROM apu_detalle d "
                + "LEFT JOIN insumo i ON i.id = d.insumo_id WHERE i." + cuales + " ORDER BY d.id");
    }

    private List<String> importes() {
        return base.leer("SELECT concat_ws('|', d.id, d.cantidad, d.costo_hora, d.costo, a.costo_total, p.total) "
                + "FROM apu_detalle d JOIN apu_seccion s ON s.id = d.seccion_id JOIN apu a ON a.id = s.apu_id "
                + "JOIN presupuesto p ON p.id = a.presupuesto_id ORDER BY d.id");
    }
}
