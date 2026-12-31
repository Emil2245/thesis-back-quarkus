package ec.uce.propuestas.proyecto.ejemplo;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import ec.uce.propuestas.cronograma.service.CronogramaService;
import ec.uce.propuestas.insumo.dto.InsumoEditarRequest;
import ec.uce.propuestas.insumo.service.InsumoCrudService;
import ec.uce.propuestas.recalculo.RecalculoService;
import ec.uce.propuestas.support.ProyectosSembrados;
import ec.uce.propuestas.support.ProyectosSembrados.Version;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Connection;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Pattern;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Plan 061: la copia de un ejemplo toma los precios que tiene ahora su base central, y solo entonces recalcula. */
@QuarkusTest
class PreciosDeLaCopiaIT {

    @Inject
    DataSource ds;

    @Inject
    CopiaProyectoService copias;

    @Inject
    InsumoCrudService insumos;

    @Inject
    RecalculoService recalculo;

    @Inject
    CronogramaService cronogramas;

    ProyectosSembrados base;
    Version lico;
    long john;

    @BeforeEach
    void migrar() {
        base = ProyectosSembrados.migrar(ds);
        base.ejecutar("UPDATE proyecto SET codigo = 'CMT-JOHN' WHERE codigo = '" + ProyectosSembrados.TULCAN + "'");
        base.cargarEjemplo(ProyectosSembrados.TULCAN, ProyectosSembrados.ADMIN);
        lico = base.version(ProyectosSembrados.LICO, 1);
        john = numero("SELECT id FROM usuario WHERE email = 'john@uce.edu.ec'");
    }

    /** Los que no tienen central son los cinco que el plan 060 dejó sin enlace. */
    @Test
    void con_los_mismos_precios_no_cambia_nada() {
        assertEquals("0 0 [395115.315500]", resumen(copiar(ProyectosSembrados.TULCAN)));
        assertEquals("0 1 [603591.860000, 567376.320000]", resumen(copiar(ProyectosSembrados.LICO)));
        assertEquals("0 4 [3299999.905614]", resumen(copiar(ProyectosSembrados.RECEP)));
    }

    /** El resultado debe ser el mismo que cambiar a mano ese precio en una copia hecha antes. */
    @Test
    void un_precio_cambiado_llega_a_las_dos_versiones_como_si_se_editara_a_mano() {
        for (String codigo : List.of(ProyectosSembrados.LICO, ProyectosSembrados.TULCAN, ProyectosSembrados.RECEP)) {
            Version ejemplo = base.version(codigo, 1);
            long aMano = id(copiar(codigo));
            long insumo = masUsado(ejemplo.proyectoId());
            BigDecimal nuevo = new BigDecimal(valor("precio_unitario", insumo))
                    .multiply(new BigDecimal("1.37"))
                    .setScale(2, RoundingMode.HALF_UP);
            base.ejecutar("UPDATE insumo SET precio_unitario = " + nuevo
                    + ", updated_at = '2026-12-27 10:00Z' WHERE id = " + valor("insumo_central_id", insumo));
            List<String> original = base.contenidoDeProyecto(ejemplo.proyectoId());

            var copia = copiar(codigo);

            assertEquals(1, copia.preciosActualizados(), codigo);
            long id = id(copia);
            assertEquals(
                    List.of(nuevo.setScale(6) + "|2026-12-27"),
                    base.leer("SELECT concat_ws('|', i.precio_unitario, (i.updated_at AT TIME ZONE 'UTC')::date) "
                            + deProyecto(id) + " AND i.codigo = '" + valor("codigo", insumo) + "'"));
            assertNotEquals(sinFechas(original), sinFechas(base.contenidoDeProyecto(id)));
            assertEquals(original, base.contenidoDeProyecto(ejemplo.proyectoId()), "el ejemplo cambió");

            String enLaOtra = base.leer("SELECT i.public_id " + deProyecto(aMano) + " AND i.codigo = '"
                            + valor("codigo", insumo) + "'")
                    .getFirst();
            QuarkusTransaction.requiringNew()
                    .timeout(300)
                    .run(() -> insumos.actualizar(
                            numero("SELECT id FROM base_insumos WHERE proyecto_id = " + aMano),
                            UUID.fromString(enLaOtra),
                            new InsumoEditarRequest(valor("descripcion", insumo), valor("unidad", insumo), nuevo)));
            assertEquals(sinFechas(base.contenidoDeProyecto(aMano)), sinFechas(base.contenidoDeProyecto(id)), codigo);

            List<String> recienCopiado = base.contenidoDeProyecto(id);
            QuarkusTransaction.requiringNew().timeout(300).run(() -> recalculo.recalcularHmProyecto(id));
            assertEquals(recienCopiado, base.contenidoDeProyecto(id), "recalcular volvió a cambiar la copia");
        }
    }

    /** La copia nace con el cronograma como estaba en el ejemplo, también si hubo que recalcular. */
    @Test
    void el_cronograma_de_la_copia_solo_sale_desactualizado_si_ya_lo_estaba() {
        assertEquals(List.of(false, false), desactualizados(copiar(ProyectosSembrados.LICO)));
        base.ejecutar("UPDATE cronograma SET total_general_revisado = 1 WHERE presupuesto_id = "
                + base.version(ProyectosSembrados.LICO, 2).id());
        assertEquals(List.of(false, true), desactualizados(copiar(ProyectosSembrados.LICO)));

        subirCentrales("true");
        var copia = copiar(ProyectosSembrados.LICO);
        assertEquals(25, copia.preciosActualizados());
        assertEquals(List.of(false, true), desactualizados(copia));
        // Y si después cambia algo, avisa como siempre.
        cambiarUnPrecio(id(copia));
        assertEquals(List.of(true, true), desactualizados(copia));
    }

    /** Cinco insumos con su central cambiado de cinco maneras; el resto, igual. */
    @Test
    void solo_vale_un_central_vivo_y_del_mismo_tipo_y_unidad() {
        List<String> ids = base.leer("SELECT i.id " + deProyecto(lico.proyectoId())
                + " AND i.tipo = 'MATERIAL' AND i.insumo_central_id IS NOT NULL ORDER BY i.id LIMIT 5");
        String doble = "precio_unitario = precio_unitario * 2, updated_at = now()";
        central(ids.get(0), "unidad = 'camión', " + doble);
        central(ids.get(1), "tipo = 'TRANSPORTE', " + doble);
        // Escribir igual la unidad de otra forma no la cambia; corregir el texto o el código, tampoco.
        central(
                ids.get(2),
                "unidad = upper(unidad) || ' ', descripcion = 'Texto corregido', codigo = 'OTRO-1', " + doble);
        central(ids.get(3), "updated_at = now()");
        base.ejecutar("DELETE FROM insumo WHERE id = " + valor("insumo_central_id", Long.parseLong(ids.get(4))));

        var copia = copiar(ProyectosSembrados.LICO);

        assertEquals("1 4", copia.preciosActualizados() + " " + copia.insumosSinBaseCentral());
        String comparar = "SELECT concat_ws(' ', o.descripcion = i.descripcion, o.unidad = i.unidad, "
                + "round(i.precio_unitario / o.precio_unitario, 2), i.updated_at = o.updated_at) "
                + deProyecto(id(copia))
                        .replace(
                                "WHERE",
                                "JOIN insumo o ON o.codigo = i.codigo AND o.base_id = "
                                        + "(SELECT id FROM base_insumos WHERE proyecto_id = " + lico.proyectoId()
                                        + ") WHERE")
                + " AND o.id = ";
        assertEquals(
                List.of("t t 1.00 t", "t t 1.00 t", "t t 2.00 f", "t t 1.00 f", "t t 1.00 t"),
                ids.stream().map(i -> base.leer(comparar + i).getFirst()).toList());
    }

    /** Una base archivada ya no se ofrece: sus precios no están vigentes. */
    @Test
    void una_base_archivada_o_borrada_deja_los_precios_del_ejemplo() {
        List<String> original = base.contenidoDeProyecto(lico.proyectoId());
        subirCentrales("true");
        base.ejecutar("UPDATE base_insumos SET archivada = true WHERE tipo = 'CENTRAL'");
        var copia = copiar(ProyectosSembrados.LICO);
        assertEquals("0 26", copia.preciosActualizados() + " " + copia.insumosSinBaseCentral());
        assertEquals(original, base.contenidoDeProyecto(id(copia)));

        base.ejecutar("DELETE FROM base_insumos WHERE tipo = 'CENTRAL'");
        copia = copiar(ProyectosSembrados.LICO);
        assertEquals("0 26 [603591.860000, 567376.320000]", resumen(copia));
    }

    @Test
    void una_fila_con_el_precio_fijado_lo_conserva() {
        long insumo = numero("SELECT d.insumo_id FROM apu_detalle d JOIN apu_seccion s ON s.id = d.seccion_id "
                + "JOIN insumo i ON i.id = d.insumo_id JOIN apu a ON a.id = s.apu_id WHERE a.presupuesto_id = "
                + lico.id()
                + " AND s.tipo = 'MANO_OBRA' AND i.insumo_central_id IS NOT NULL GROUP BY 1 HAVING count(*) > 1 "
                + "ORDER BY 1 LIMIT 1");
        long fila = numero("SELECT min(id) FROM apu_detalle WHERE insumo_id = " + insumo);
        base.ejecutar("UPDATE apu_detalle SET tarifa_jornal = 7.77 WHERE id = " + fila);
        QuarkusTransaction.requiringNew().run(() -> recalculo.recalcularHmProyecto(lico.proyectoId()));
        central("" + insumo, "precio_unitario = 9.99, updated_at = now()");

        var copia = copiar(ProyectosSembrados.LICO);

        assertEquals(1, copia.preciosActualizados());
        // De todas las filas de ese insumo, solo la fijada sigue con el costo que tenía.
        assertEquals(
                List.of(
                        "7.770000|true|1",
                        "|false|" + numero("SELECT count(*) - 1 FROM apu_detalle WHERE insumo_id = " + insumo)),
                base
                        .leer("SELECT concat(n.tarifa_jornal, '|', (n.costo = o.costo)::text, '|', count(*)) "
                                + "FROM (" + filas(id(copia)) + ") n JOIN (" + filas(lico.proyectoId())
                                + ") o USING (version, apu, tipo, orden) WHERE o.insumo = '" + valor("codigo", insumo)
                                + "' GROUP BY n.tarifa_jornal, n.costo = o.costo ORDER BY 1 DESC")
                        .stream()
                        .sorted((a, b) -> b.startsWith("|") ? -1 : 1)
                        .toList());
    }

    @Test
    void tambien_toma_los_precios_vigentes_si_solo_se_copia_la_estructura() {
        subirCentrales("true");
        var copia = copias.copiarEjemplo(lico.proyecto(), john, new CopiarProyectoRequest(null, "ESTRUCTURA"));
        assertEquals("25 1 [0.000000]", resumen(copia));
        long todo = id(copiar(ProyectosSembrados.LICO));
        // Los APU son los de la copia completa; solo faltan las cantidades.
        String apus = "SELECT to_jsonb(a) - '{id,public_id,presupuesto_id,created_at,updated_at}'::text[] FROM apu a "
                + "JOIN presupuesto p ON p.id = a.presupuesto_id AND p.es_vigente WHERE p.proyecto_id = ";
        assertEquals(base.leer(apus + todo + " ORDER BY 1"), base.leer(apus + id(copia) + " ORDER BY 1"));
        assertEquals(
                List.of("0"),
                base.leer("SELECT count(*) FROM rubro r JOIN apu a ON a.id = r.apu_id JOIN presupuesto p "
                        + "ON p.id = a.presupuesto_id WHERE p.proyecto_id = " + id(copia)
                        + " AND r.precio_unitario <> a.precio_unitario"));
    }

    // ── Cambios en la base central mientras se copia ─────────────────────────────────────────────────

    /** Cambiar precios no hace esperar a la copia, que se queda con los que había. */
    @Test
    void un_cambio_de_precios_sin_confirmar_no_se_ve_ni_bloquea() throws Exception {
        List<String> original = base.contenidoDeProyecto(lico.proyectoId());
        try (Connection admin = ds.getConnection();
                Statement st = admin.createStatement()) {
            admin.setAutoCommit(false);
            try {
                st.executeUpdate(SUBIR_CENTRALES + "true");
                var copia = copiar(ProyectosSembrados.LICO);
                assertEquals(0, copia.preciosActualizados());
                assertEquals(original, base.contenidoDeProyecto(id(copia)));
                admin.commit();
                assertEquals(original, base.contenidoDeProyecto(id(copia)));
            } finally {
                admin.rollback();
                admin.setAutoCommit(true);
            }
        }
        assertEquals(25, copiar(ProyectosSembrados.LICO).preciosActualizados());
    }

    /** Un administrador sube y baja todos los precios sin parar: cada copia sale entera con unos o con otros. */
    @Test
    void ninguna_copia_mezcla_precios_de_antes_y_de_despues() throws Exception {
        String proporciones = "SELECT string_agg(DISTINCT round(i.precio_unitario / o.precio_unitario, 3)::text, ' ') "
                + "FROM insumo i JOIN base_insumos b ON b.id = i.base_id JOIN insumo o ON o.codigo = i.codigo AND "
                + "o.base_id = (SELECT id FROM base_insumos WHERE proyecto_id = " + lico.proyectoId()
                + ") WHERE i.insumo_central_id IS NOT NULL AND b.proyecto_id = ";
        AtomicBoolean parar = new AtomicBoolean();
        List<String> vistas = new ArrayList<>();
        try (var hilos = Executors.newSingleThreadExecutor()) {
            Future<Integer> cambios = hilos.submit(() -> {
                int n = 0;
                for (; !parar.get(); n++) {
                    base.ejecutar("UPDATE insumo SET precio_unitario = precio_unitario " + (n % 2 == 0 ? "* 2" : "/ 2")
                            + " WHERE base_id IN (SELECT id FROM base_insumos WHERE tipo = 'CENTRAL')");
                }
                return n;
            });
            try {
                for (int i = 0; i < 12; i++) {
                    var copia = copiar(ProyectosSembrados.LICO);
                    String vista = base.leer(proporciones + id(copia)).getFirst();
                    vistas.add(vista + " " + copia.preciosActualizados());
                    long id = id(copia);
                    List<String> recienCopiado = base.contenidoDeProyecto(id);
                    QuarkusTransaction.requiringNew().run(() -> recalculo.recalcularHmProyecto(id));
                    assertEquals(recienCopiado, base.contenidoDeProyecto(id), "importes de otros precios");
                }
            } finally {
                parar.set(true);
            }
            assertTrue(cambios.get() > 12, "cambios de precio: " + cambios.get());
        }
        assertTrue(vistas.stream().allMatch(v -> v.equals("1.000 0") || v.equals("2.000 25")), vistas.toString());
    }

    /** Sin esperar a quien borra, la copia guardaría un enlace a un insumo que ya no existe y daría un 500. */
    @Test
    void si_estan_borrando_la_base_central_la_copia_espera_y_sale_sin_enlaces() throws Exception {
        try (Connection admin = ds.getConnection();
                Statement st = admin.createStatement();
                var hilos = Executors.newSingleThreadExecutor()) {
            admin.setAutoCommit(false);
            try {
                st.executeUpdate("DELETE FROM base_insumos WHERE tipo = 'CENTRAL'");
                Future<CopiaProyectoResponse> copia = hilos.submit(() -> copiar(ProyectosSembrados.LICO));
                base.esperarBloqueo();
                admin.commit();
                assertEquals("0 26 [603591.860000, 567376.320000]", resumen(copia.get()));
            } finally {
                admin.rollback();
                admin.setAutoCommit(true);
            }
        }
    }

    /** Al revés: quien borra espera a la copia, y después le quita los enlaces. */
    @Test
    void borrar_la_base_central_espera_a_la_copia_en_marcha() throws Exception {
        try (var hilos = Executors.newSingleThreadExecutor()) {
            List<Future<?>> borrado = new ArrayList<>();
            var copia = QuarkusTransaction.requiringNew().call(() -> {
                var hecha = copiar(ProyectosSembrados.LICO);
                borrado.add(hilos.submit(() -> base.ejecutar("DELETE FROM base_insumos WHERE tipo = 'CENTRAL'")));
                base.esperarBloqueo();
                return hecha;
            });
            borrado.getFirst().get();
            assertEquals("0 1 [603591.860000, 567376.320000]", resumen(copia));
            assertEquals(
                    List.of("26|0"),
                    base.leer("SELECT concat_ws('|', count(*), count(i.insumo_central_id)) " + deProyecto(id(copia))));
        }
    }

    /** Lo mismo con un insumo de la base personal del dueño que un APU usa directamente. */
    @Test
    void si_estan_borrando_el_central_de_un_insumo_personal_la_copia_espera() throws Exception {
        base.ejecutar("INSERT INTO base_insumos (nombre, tipo) VALUES ('Otra', 'CENTRAL')");
        base.ejecutar("INSERT INTO insumo (base_id, codigo, tipo, descripcion, unidad, precio_unitario) "
                + "SELECT max(id), 'C-1', 'MATERIAL', 'Cal', 'kg', 5 FROM base_insumos");
        base.ejecutar("INSERT INTO base_insumos (nombre, tipo, usuario_id) VALUES ('Mis precios', 'PERSONAL', "
                + lico.usuarioId() + ")");
        base.ejecutar("INSERT INTO insumo (base_id, codigo, tipo, descripcion, unidad, precio_unitario, "
                + "insumo_central_id) SELECT max(b.id), 'MIO-1', 'MATERIAL', 'Cal', 'kg', 5, "
                + "(SELECT max(id) FROM insumo) FROM base_insumos b");
        base.ejecutar("UPDATE apu_detalle SET insumo_id = (SELECT max(id) FROM insumo) WHERE id = "
                + "(SELECT min(d.id) FROM apu_detalle d JOIN apu_seccion s ON s.id = d.seccion_id JOIN apu a "
                + "ON a.id = s.apu_id WHERE s.tipo = 'MATERIAL' AND a.presupuesto_id = " + lico.id() + ")");
        try (Connection admin = ds.getConnection();
                Statement st = admin.createStatement();
                var hilos = Executors.newSingleThreadExecutor()) {
            admin.setAutoCommit(false);
            try {
                st.executeUpdate("DELETE FROM base_insumos WHERE nombre = 'Otra'");
                Future<CopiaProyectoResponse> copia = hilos.submit(() -> copiar(ProyectosSembrados.LICO));
                base.esperarBloqueo();
                admin.commit();
                assertEquals(
                        List.of("MIO-1|false"),
                        base.leer("SELECT concat_ws('|', i.codigo, (i.insumo_central_id IS NOT NULL)::text) "
                                + deProyecto(id(copia.get())) + " AND i.codigo = 'MIO-1'"));
            } finally {
                admin.rollback();
                admin.setAutoCommit(true);
            }
        }
    }

    @Test
    void dos_copias_a_la_vez_con_precios_nuevos_salen_iguales() throws Exception {
        subirCentrales("true");
        try (var hilos = Executors.newFixedThreadPool(2)) {
            Future<CopiaProyectoResponse> una = hilos.submit(() -> copiar(ProyectosSembrados.TULCAN));
            Future<CopiaProyectoResponse> otra = hilos.submit(() -> copiar(ProyectosSembrados.TULCAN));
            assertEquals(621, una.get().preciosActualizados());
            assertEquals(
                    sinFechas(base.contenidoDeProyecto(id(una.get()))),
                    sinFechas(base.contenidoDeProyecto(id(otra.get()))));
        }
    }

    /** El recálculo es lo último: si un importe no cabe, tampoco queda el proyecto. */
    @Test
    void si_el_recalculo_falla_no_queda_nada() {
        base.ejecutar("UPDATE insumo SET precio_unitario = 99999999 WHERE base_id IN "
                + "(SELECT id FROM base_insumos WHERE tipo = 'CENTRAL')");
        long antes = numero("SELECT count(*) FROM proyecto");
        assertThrows(RuntimeException.class, () -> copiar(ProyectosSembrados.LICO));
        assertEquals(antes, numero("SELECT count(*) FROM proyecto"));
    }

    // ── Apoyo ────────────────────────────────────────────────────────────────────────────────────────

    private static final String SUBIR_CENTRALES = "UPDATE insumo SET precio_unitario = precio_unitario * 1.1, "
            + "updated_at = now() WHERE base_id IN (SELECT id FROM base_insumos WHERE tipo = 'CENTRAL') AND ";

    private void subirCentrales(String cuales) {
        base.ejecutar(SUBIR_CENTRALES + cuales);
    }

    private void central(String insumoDelEjemplo, String cambio) {
        base.ejecutar("UPDATE insumo SET " + cambio + " WHERE id = (SELECT insumo_central_id FROM insumo WHERE id = "
                + insumoDelEjemplo + ")");
    }

    private void cambiarUnPrecio(long proyecto) {
        String[] f = base.leer("SELECT concat_ws('|', b.id, i.public_id, i.descripcion, i.unidad) "
                        + deProyecto(proyecto) + " AND i.id IN (SELECT insumo_id FROM apu_detalle) ORDER BY i.id")
                .getFirst()
                .split("\\|");
        insumos.actualizar(
                Long.parseLong(f[0]),
                UUID.fromString(f[1]),
                new InsumoEditarRequest(f[2], f[3], new BigDecimal("88.88")));
    }

    private CopiaProyectoResponse copiar(String codigo) {
        UUID ejemplo = UUID.fromString(
                base.leer("SELECT public_id FROM proyecto WHERE disponible_para_copiar AND codigo = '" + codigo + "'")
                        .getFirst());
        return copias.copiarEjemplo(ejemplo, john, new CopiarProyectoRequest(null, null));
    }

    private long id(CopiaProyectoResponse copia) {
        return numero(
                "SELECT id FROM proyecto WHERE public_id = '" + copia.proyecto().id() + "'");
    }

    /** Precios cambiados, insumos sin central y total de cada versión. */
    private String resumen(CopiaProyectoResponse copia) {
        return copia.preciosActualizados() + " " + copia.insumosSinBaseCentral() + " "
                + base.leer("SELECT total FROM presupuesto WHERE proyecto_id = " + id(copia) + " ORDER BY version");
    }

    private List<Boolean> desactualizados(CopiaProyectoResponse copia) {
        return base
                .leer("SELECT public_id FROM presupuesto WHERE proyecto_id = " + id(copia) + " ORDER BY version")
                .stream()
                .map(p -> cronogramas.obtener(UUID.fromString(p), john).desactualizado())
                .toList();
    }

    private long masUsado(long proyecto) {
        return numero("SELECT i.id " + deProyecto(proyecto) + " AND i.insumo_central_id IS NOT NULL "
                + "ORDER BY (SELECT count(*) FROM apu_detalle d WHERE d.insumo_id = i.id) DESC, i.id LIMIT 1");
    }

    private String valor(String columna, long insumo) {
        return base.leer("SELECT " + columna + " FROM insumo WHERE id = " + insumo)
                .getFirst();
    }

    private static String deProyecto(long proyecto) {
        return "FROM insumo i JOIN base_insumos b ON b.id = i.base_id WHERE b.proyecto_id = " + proyecto;
    }

    private static String filas(long proyecto) {
        return "SELECT p.version, a.codigo apu, s.tipo, d.orden, i.codigo insumo, d.tarifa_jornal, d.costo FROM apu_detalle d "
                + "JOIN apu_seccion s ON s.id = d.seccion_id JOIN apu a ON a.id = s.apu_id "
                + "JOIN presupuesto p ON p.id = a.presupuesto_id LEFT JOIN insumo i ON i.id = d.insumo_id "
                + "WHERE p.proyecto_id = " + proyecto;
    }

    private static final Pattern FECHAS = Pattern.compile("\"(updated_at|fecha_revision|total_general_revisado|"
            + "presupuesto_fingerprint_revisado)\": (\"[^\"]*\"|[0-9.]+)");

    /** Editar a mano pone otra fecha al precio y deja el cronograma sin revisar; en lo demás deben ser iguales. */
    private static List<String> sinFechas(List<String> contenido) {
        return contenido.stream()
                .map(f -> FECHAS.matcher(f).replaceAll("$1"))
                .sorted()
                .toList();
    }

    private long numero(String sql) {
        return Long.parseLong(base.leer(sql).getFirst());
    }
}
