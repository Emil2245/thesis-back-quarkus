package ec.uce.propuestas.apu.service;

import static org.junit.jupiter.api.Assertions.assertEquals;

import ec.uce.propuestas.support.ObraApi;
import ec.uce.propuestas.usuario.auth.RecordingEnviadorCorreo;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** H-18 — las filas de una sección van siempre de 1 a n, también después de borrar una. */
@QuarkusTest
class OrdenDeFilasIT {

    @Inject
    RecordingEnviadorCorreo mailbox;

    @Inject
    DataSource ds;

    private ObraApi obra;
    private String apuId;

    @BeforeEach
    void apuConTresMateriales() {
        obra = ObraApi.nueva(mailbox, "orden-" + UUID.randomUUID() + "@ex.com");
        apuId = obra.apu("ORD");
        for (String codigo : List.of("A", "B", "C")) {
            obra.fila(apuId, "MATERIAL", obra.insumo(codigo, "MATERIAL", "1.00"), "1", null);
        }
    }

    @Test
    void borrar_una_fila_no_deja_huecos() throws SQLException {
        obra.req()
                .delete("/api/v1/apus/" + apuId + "/detalles/" + fila("A"))
                .then()
                .statusCode(200);

        assertEquals(List.of("B1", "C2"), filas());
        assertEquals(List.of(1, 2), ordenesGuardados());
        mover("C", 2);
        assertEquals(List.of("B1", "C2"), filas());
        mover("C", 1);
        assertEquals(List.of("C1", "B2"), filas());
    }

    /** Antes el borrado dejaba huecos: el APU los muestra seguidos y mover una fila los corrige. */
    @Test
    void unas_filas_guardadas_con_huecos_se_ven_seguidas_y_se_pueden_mover() throws SQLException {
        ejecutar("UPDATE apu_detalle SET orden = orden * 3 WHERE seccion_id IN (SELECT s.id FROM apu_seccion s "
                + "JOIN apu a ON a.id = s.apu_id WHERE a.public_id = ?::uuid AND s.tipo = 'MATERIAL')");
        assertEquals(List.of(3, 6, 9), ordenesGuardados());

        assertEquals(List.of("A1", "B2", "C3"), filas());
        mover("C", 2);
        assertEquals(List.of("A1", "C2", "B3"), filas());
        assertEquals(List.of(1, 2, 3), ordenesGuardados());
    }

    private void mover(String codigo, int posicion) {
        obra.req()
                .body(Map.of("orden", posicion))
                .patch("/api/v1/apus/" + apuId + "/detalles/" + fila(codigo))
                .then()
                .statusCode(200);
    }

    private String fila(String codigo) {
        return obra.leer("/api/v1/apus/" + apuId)
                .getString("secciones.find { it.tipo == 'MATERIAL' }.detalles.find { it.descripcion == 'Insumo "
                        + codigo + "' }.id");
    }

    /** Código y orden de cada fila de materiales, como los da la API. */
    private List<String> filas() {
        List<Map<String, Object>> detalles =
                obra.leer("/api/v1/apus/" + apuId).getList("secciones.find { it.tipo == 'MATERIAL' }.detalles");
        return detalles.stream()
                .map(d -> d.get("descripcion").toString().substring("Insumo ".length()) + d.get("orden"))
                .toList();
    }

    private List<Integer> ordenesGuardados() throws SQLException {
        try (Connection c = ds.getConnection();
                PreparedStatement ps = c.prepareStatement(
                        "SELECT d.orden FROM apu_detalle d JOIN apu_seccion s ON s.id = d.seccion_id "
                                + "JOIN apu a ON a.id = s.apu_id WHERE a.public_id = ?::uuid AND s.tipo = 'MATERIAL' "
                                + "ORDER BY d.orden")) {
            ps.setString(1, apuId);
            List<Integer> ordenes = new ArrayList<>();
            try (var rs = ps.executeQuery()) {
                while (rs.next()) ordenes.add(rs.getInt(1));
            }
            return ordenes;
        }
    }

    private void ejecutar(String sql) throws SQLException {
        try (Connection c = ds.getConnection();
                PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, apuId);
            ps.executeUpdate();
        }
    }
}
