package ec.uce.propuestas.documento.exportacion;

import static org.junit.jupiter.api.Assertions.assertEquals;

import ec.uce.propuestas.support.ObraApi;
import ec.uce.propuestas.usuario.UsuarioRepository;
import ec.uce.propuestas.usuario.auth.RecordingEnviadorCorreo;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import java.math.BigDecimal;
import java.sql.SQLException;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;

/** El presupuesto lleva el mismo peso que el cronograma, con él o sin él (plan 067). */
@QuarkusTest
class PesoRelativoIT {

    @Inject
    RecordingEnviadorCorreo mailbox;

    @Inject
    CapturaDocumentoService captura;

    @Inject
    UsuarioRepository usuarios;

    @Inject
    DataSource ds;

    @Test
    void sin_cronograma_tambien_hay_pesos_y_son_los_que_luego_guarda() throws Exception {
        ObraApi obra = obra("peso-cronograma@ex.com", "1", "2", "0.37", "2");

        var sin = pesos(obra, "peso-cronograma@ex.com");
        assertEquals(0, suma(sin).compareTo(new BigDecimal("100")));
        assertEquals(new BigDecimal("18.62197393"), sin.get("1.1"));

        obra.cronograma(3);
        assertEquals(sin, pesosDelCronograma(obra));
        assertEquals(sin, pesos(obra, "peso-cronograma@ex.com"));
    }

    /** Tres iguales dan 33.33333333 y falta 0.00000001: va al primero por ítem y, con el mismo ítem, por id. */
    @Test
    void el_residual_va_al_mismo_rubro_que_en_el_cronograma() throws Exception {
        ObraApi obra = obra("peso-empate@ex.com", "1", "1", "1");
        sql("UPDATE rubro SET item = '1.1' WHERE id IN " + rubrosDe(obra));
        // Reescribir el primero lo deja físicamente al final: la consulta, sin ORDER BY, lo devuelve el último.
        sql("UPDATE rubro SET codigo = 'PRIMERO' WHERE id = (SELECT min(id) FROM rubro WHERE id IN " + rubrosDe(obra)
                + ")");

        var pesos = rubros(obra, "peso-empate@ex.com");
        assertEquals(
                List.of("PRIMERO"),
                pesos.stream()
                        .filter(r -> r.pesoRelativo().compareTo(new BigDecimal("33.33333334")) == 0)
                        .map(SnapshotDocumento.Rubro::codigo)
                        .toList());

        obra.cronograma(3);
        var guardados = new TreeMap<String, BigDecimal>();
        leer(obra, "r.public_id::text", guardados);
        for (var r : pesos) assertEquals(guardados.get(r.id().toString()), r.pesoRelativo(), r.codigo());
    }

    @Test
    void un_solo_rubro_pesa_cien_y_sin_precio_todos_pesan_cero() {
        ObraApi uno = obra("peso-uno@ex.com", "3");
        assertEquals(Map.of("1.1", new BigDecimal("100.00000000")), pesos(uno, "peso-uno@ex.com"));

        ObraApi cero = ObraApi.nueva(mailbox, "peso-cero@ex.com");
        String capitulo = cero.capitulo("Obra");
        cero.rubro(capitulo, cero.apu("A1"), "1");
        cero.rubro(capitulo, cero.apu("A2"), "1");
        var nada = new BigDecimal("0E-8");
        assertEquals(Map.of("1.1", nada, "1.2", nada), pesos(cero, "peso-cero@ex.com"));
    }

    /** Un rubro por cantidad, todos al mismo precio. */
    private ObraApi obra(String email, String... cantidades) {
        ObraApi obra = ObraApi.nueva(mailbox, email);
        String capitulo = obra.capitulo("Obra");
        String insumo = obra.insumo("MT-1", "MATERIAL", "5.61");
        for (int i = 0; i < cantidades.length; i++) {
            String apu = obra.apu("A" + i);
            obra.fila(apu, "MATERIAL", insumo, "1", null);
            obra.rubro(capitulo, apu, cantidades[i]);
        }
        return obra;
    }

    private List<SnapshotDocumento.Rubro> rubros(ObraApi obra, String email) {
        long usuario = usuarios.findByEmail(email).orElseThrow().id;
        return captura.capturar(
                        UUID.fromString(obra.presupuestoId),
                        usuario,
                        "presupuesto",
                        new OpcionesDocumento("pdf", Map.of()))
                .capitulos()
                .getFirst()
                .rubros();
    }

    private Map<String, BigDecimal> pesos(ObraApi obra, String email) {
        var out = new TreeMap<String, BigDecimal>();
        for (var r : rubros(obra, email)) out.put(r.item(), r.pesoRelativo());
        return out;
    }

    private static BigDecimal suma(Map<String, BigDecimal> pesos) {
        return pesos.values().stream().reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private Map<String, BigDecimal> pesosDelCronograma(ObraApi obra) throws SQLException {
        var out = new TreeMap<String, BigDecimal>();
        leer(obra, "r.item", out);
        return out;
    }

    private void leer(ObraApi obra, String clave, Map<String, BigDecimal> out) throws SQLException {
        try (var c = ds.getConnection();
                var r = c.createStatement()
                        .executeQuery("SELECT " + clave + ", a.peso_ponderado FROM actividad a JOIN rubro r "
                                + "ON r.id = a.rubro_id WHERE r.id IN " + rubrosDe(obra))) {
            while (r.next()) out.put(r.getString(1), r.getBigDecimal(2));
        }
    }

    private static String rubrosDe(ObraApi obra) {
        return "(SELECT x.id FROM rubro x JOIN capitulo c ON c.id = x.capitulo_id JOIN presupuesto p "
                + "ON p.id = c.presupuesto_id WHERE p.public_id = '" + obra.presupuestoId + "')";
    }

    private void sql(String sentencia) throws SQLException {
        try (var c = ds.getConnection();
                var s = c.createStatement()) {
            s.executeUpdate(sentencia);
        }
    }
}
