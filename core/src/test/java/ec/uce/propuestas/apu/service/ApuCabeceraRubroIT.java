package ec.uce.propuestas.apu.service;

import static org.junit.jupiter.api.Assertions.assertEquals;

import ec.uce.propuestas.support.ObraApi;
import ec.uce.propuestas.usuario.auth.RecordingEnviadorCorreo;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** H-3.2 — el rubro sigue siempre el código, la descripción y la unidad de su APU. */
@QuarkusTest
class ApuCabeceraRubroIT {

    @Inject
    RecordingEnviadorCorreo mailbox;

    @Test
    void editar_la_cabecera_del_apu_actualiza_su_rubro_y_no_los_demas() {
        ObraApi obra = ObraApi.nueva(mailbox, "h32-cabecera@ex.com");
        String mo = obra.insumo("MO-1", "MANO_OBRA", "10");
        String a1 = obra.apu("A1");
        String a2 = obra.apu("A2");
        obra.fila(a1, "MANO_OBRA", mo, "1", "1");
        obra.fila(a2, "MANO_OBRA", mo, "1", "1");
        String capitulo = obra.capitulo("Obra");
        obra.rubro(capitulo, a1, "2");
        obra.rubro(capitulo, a2, "3");
        String copia = obra.duplicarVersion();

        obra.req()
                .body(Map.of("codigo", "NUEVO", "descripcion", "Descripción nueva", "unidad", "m3"))
                .patch("/api/v1/apus/" + a1)
                .then()
                .statusCode(200);

        var arbol = obra.arbol(obra.presupuestoId);
        assertEquals(List.of("NUEVO", "A2"), arbol.getList("capitulos[0].rubros.codigo"));
        assertEquals(List.of("Descripción nueva", "APU A2"), arbol.getList("capitulos[0].rubros.descripcion"));
        assertEquals(List.of("m3", "u"), arbol.getList("capitulos[0].rubros.unidad"));
        assertEquals(List.of("1.1", "1.2"), arbol.getList("capitulos[0].rubros.item"));
        assertEquals("52.500000", arbol.getString("totalGeneral"));
        // Cada versión tiene su propio APU: la copia no cambia.
        assertEquals(List.of("A1", "A2"), obra.arbol(copia).getList("capitulos[0].rubros.codigo"));
    }

    @Test
    void editar_solo_la_unidad_conserva_codigo_y_descripcion_del_rubro() {
        ObraApi obra = ObraApi.nueva(mailbox, "h32-unidad@ex.com");
        String a1 = obra.apu("A1");
        obra.rubro(obra.capitulo("Obra"), a1, "2");

        obra.req()
                .body(Map.of("unidad", "m2"))
                .patch("/api/v1/apus/" + a1)
                .then()
                .statusCode(200);

        var arbol = obra.arbol(obra.presupuestoId);
        assertEquals("m2", arbol.getString("capitulos[0].rubros[0].unidad"));
        assertEquals("A1", arbol.getString("capitulos[0].rubros[0].codigo"));
        assertEquals("APU A1", arbol.getString("capitulos[0].rubros[0].descripcion"));
    }
}
