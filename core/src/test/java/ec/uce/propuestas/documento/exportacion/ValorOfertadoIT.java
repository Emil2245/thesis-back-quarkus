package ec.uce.propuestas.documento.exportacion;

import static org.junit.jupiter.api.Assertions.assertEquals;

import ec.uce.propuestas.support.ObraApi;
import ec.uce.propuestas.usuario.UsuarioRepository;
import ec.uce.propuestas.usuario.auth.RecordingEnviadorCorreo;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** H-4.1 — la hoja del APU y el presupuesto exportados muestran el mismo precio unitario. */
@QuarkusTest
class ValorOfertadoIT {

    @Inject
    RecordingEnviadorCorreo mailbox;

    @Inject
    CapturaDocumentoService captura;

    @Inject
    UsuarioRepository usuarios;

    @Test
    void valor_ofertado_costo_total_y_precio_unitario_son_la_misma_cifra() {
        String email = "h41-ofertado@ex.com";
        ObraApi obra = ObraApi.nueva(mailbox, email);
        String apu = obra.apu("A1");
        obra.fila(apu, "MANO_OBRA", obra.insumo("MO-1", "MANO_OBRA", "5.28"), "0.9986", "1");
        obra.rubro(obra.capitulo("Obra"), apu, "1");
        long usuario = usuarios.findByEmail(email).orElseThrow().id;

        var snapshot = captura.capturar(
                UUID.fromString(obra.presupuestoId), usuario, "apus", new OpcionesDocumento("pdf", Map.of()));
        var pie = ApuDocumentoProyeccion.proyectar(snapshot).apus().getFirst().pie();

        // 5.28 × 0.9986 = 5.272608 → 5.27; HM = 0.05 × 5.27 = 0.2635 → 0.26
        assertEquals(new BigDecimal("5.53"), pie.costoTotal().setScale(2, RoundingMode.UNNECESSARY));
        assertEquals(new BigDecimal("5.53"), pie.valorOfertado().setScale(2, RoundingMode.UNNECESSARY));
        assertEquals(snapshot.capitulos().getFirst().rubros().getFirst().precioUnitario(), pie.valorOfertado());
    }
}
