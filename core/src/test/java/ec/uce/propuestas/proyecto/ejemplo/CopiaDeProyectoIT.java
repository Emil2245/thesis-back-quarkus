package ec.uce.propuestas.proyecto.ejemplo;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import ec.uce.propuestas.common.TablaCopiada;
import ec.uce.propuestas.proyecto.dto.ProyectoResponse;
import ec.uce.propuestas.recalculo.RecalculoService;
import ec.uce.propuestas.support.ProyectosSembrados;
import ec.uce.propuestas.support.ProyectosSembrados.Version;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import jakarta.persistence.EntityManagerFactory;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Stream;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Plan 055: la copia de un ejemplo es igual fila a fila, no se deja columnas y no toca el original. */
@QuarkusTest
class CopiaDeProyectoIT {

    @Inject
    DataSource ds;

    @Inject
    EntityManagerFactory fabrica;

    @Inject
    CopiaProyectoService copias;

    @Inject
    RecalculoService recalculo;

    ProyectosSembrados base;
    long john;

    @BeforeEach
    void migrar() {
        base = ProyectosSembrados.migrar(ds);
        base.ejecutar("UPDATE proyecto SET codigo = 'CMT-JOHN' WHERE codigo = '" + ProyectosSembrados.TULCAN + "'");
        base.cargarEjemplo(ProyectosSembrados.TULCAN, ProyectosSembrados.ADMIN);
        john = numero("SELECT id FROM usuario WHERE email = 'john@uce.edu.ec'");
    }

    /** Si falla por una columna nueva, decláralo en {@link CopiaDeProyecto}: se copia, se asigna o se omite. */
    @Test
    void cada_columna_y_cada_tabla_del_proyecto_esta_decidida() {
        List<TablaCopiada> tablas = new ArrayList<>(CopiaDeProyecto.TABLAS);
        tablas.add(CopiaDeProyecto.PROYECTO);
        tablas.add(CopiaDeProyecto.FIRMANTES);
        for (TablaCopiada t : tablas) {
            List<String> declaradas = Stream.of(t.copiadas(), t.asignadas().keySet(), t.sinCopiar())
                    .flatMap(c -> c.stream())
                    .sorted()
                    .toList();
            assertEquals(base.columnas(t.nombre()), declaradas, t.nombre());
        }
        Set<String> conocidas = new TreeSet<>(Set.of("firmante"));
        CopiaDeProyecto.TABLAS.forEach(t -> conocidas.add(t.nombre()));
        // Las filas de APU usan insumos y las copia CopiaDeVersion, con sus propias pruebas.
        conocidas.add("apu_detalle");
        assertEquals(
                conocidas,
                new TreeSet<>(
                        base.leer("SELECT DISTINCT conrelid::regclass::text FROM pg_constraint WHERE contype = 'f' "
                                + "AND confrelid::regclass::text IN ('proyecto', 'base_insumos', 'insumo')")));
    }

    @Test
    void la_copia_es_igual_fila_a_fila_y_el_original_no_cambia() {
        Map<String, List<String>> totales = Map.of(
                ProyectosSembrados.TULCAN, List.of("395115.315500"),
                ProyectosSembrados.LICO, List.of("603591.860000", "567376.320000"),
                ProyectosSembrados.RECEP, List.of("3299999.905614"));
        for (var ejemplo : totales.entrySet()) {
            Version origen = base.version(ejemplo.getKey(), 1);
            List<String> antes = base.contenidoDeProyecto(origen.proyectoId());

            long copia = copiar(origen, null);

            assertEquals(antes, base.contenidoDeProyecto(copia), ejemplo.getKey());
            assertEquals(ejemplo.getValue(), totales(copia));
            assertNotEquals(0, enlazados(copia), ejemplo.getKey());
            QuarkusTransaction.requiringNew().timeout(300).run(() -> recalculo.recalcularHmProyecto(copia));
            assertEquals(antes, base.contenidoDeProyecto(copia), "recalcular cambió la copia de " + ejemplo.getKey());
            assertEquals(antes, base.contenidoDeProyecto(origen.proyectoId()), "el original cambió");
            assertEquals(
                    List.of("BORRADOR|false|" + john + "|0"),
                    base.leer(
                            "SELECT concat_ws('|', estado, disponible_para_copiar::text, usuario_id, (SELECT count(*) "
                                    + "FROM firmante f WHERE f.proyecto_id = y.id)) FROM proyecto y WHERE id = "
                                    + copia));
        }
    }

    /** Lo mismo con valores en todas las columnas que los ejemplos dejan vacías o de fábrica. */
    @Test
    void no_se_pierde_nada_de_lo_que_los_ejemplos_no_usan() {
        Version origen = base.version(ProyectosSembrados.LICO, 1);
        String suyo = " WHERE proyecto_id = " + origen.proyectoId();
        base.ejecutar("UPDATE proyecto SET logo = '\\x89504e47', titulo_et_1 = 'Uno', titulo_et_2 = 'Dos', "
                + "descripcion = 'D', fecha_inicio = '2026-01-05', subdireccion_institucional = 'Sub' WHERE id = "
                + origen.proyectoId());
        base.ejecutar("INSERT INTO firmante (proyecto_id, nombre, cargo, rol, orden) VALUES (" + origen.proyectoId()
                + ", 'Persona', 'Cargo', 'APROBADO', 1)");
        base.ejecutar("UPDATE parametros_proyecto SET porcentaje_herramienta_menor = 0.061234, iva = 0.12, "
                + "porcentaje_indirecto = 0.212345, moneda = 'EUR', mostrar_secciones_vacias = false, "
                + "sufijos_seccion_activos = false, mostrar_subtotales_seccion = false, mostrar_subtotales_pie = true, "
                + "mostrar_nombre_proyecto_header = true, enumerar_apus = true, mensaje_footer = 'Pie', "
                + "modo_codigo_rubro = 'MANUAL', ci_individual_habilitado = true, redondeo_costo_hora = 5, "
                + "redondeo_costo_fila = NULL, redondeo_subtotales = 4, redondeo_costo_directo = 3, "
                + "redondeo_costo_indirecto = 4, redondeo_precio_unitario = 3, redondeo_renglon = 2, "
                + "redondeo_empates = 'HALF_EVEN'" + suyo);
        base.ejecutar("UPDATE presupuesto SET notas = 'Nota ' || version, porcentaje_indirecto = 0.1234" + suyo);
        base.ejecutar("UPDATE presupuesto SET origen_id = " + origen.id() + suyo + " AND version = 2");
        base.ejecutar("UPDATE insumo SET updated_at = now() - interval '200 days'");
        base.ejecutar("INSERT INTO recalculo_pendiente (proyecto_id) VALUES (" + origen.proyectoId() + ")");
        List<String> antes = base.contenidoDeProyecto(origen.proyectoId());
        assertTrue(antes.stream().anyMatch(f -> f.contains("copia de | 1t")), antes.toString());

        long copia = copiar(origen, "  Mi obra ");

        assertEquals(antes, base.contenidoDeProyecto(copia));
        assertEquals(List.of("Mi obra"), base.leer("SELECT nombre_proyecto FROM proyecto WHERE id = " + copia));
        assertEquals(List.of("0"), base.leer("SELECT count(*) FROM firmante WHERE proyecto_id = " + copia));
    }

    /** Un insumo de la base personal del administrador no debe quedar enlazado desde el proyecto de otro. */
    @Test
    void un_insumo_que_no_es_del_proyecto_se_vuelve_propio_con_su_precio_y_su_fecha() {
        Version origen = base.version(ProyectosSembrados.LICO, 1);
        base.ejecutar("INSERT INTO base_insumos (nombre, tipo, usuario_id) VALUES ('Mis precios', 'PERSONAL', "
                + origen.usuarioId() + ")");
        String codigo = base.leer("SELECT i.codigo FROM insumo i JOIN base_insumos b ON b.id = i.base_id "
                        + "WHERE b.proyecto_id = " + origen.proyectoId() + " AND i.tipo = 'MATERIAL' ORDER BY i.id")
                .getFirst();
        base.ejecutar("INSERT INTO insumo (base_id, codigo, tipo, descripcion, unidad, precio_unitario, "
                + "updated_at) SELECT max(id), '" + codigo + "', 'MATERIAL', 'Otro material', 'kg', 7.654321, "
                + "'2025-03-04 12:00Z' FROM base_insumos");
        base.ejecutar("UPDATE apu_detalle SET insumo_id = (SELECT max(id) FROM insumo) WHERE id IN "
                + "(SELECT d.id FROM apu_detalle d JOIN apu_seccion s ON s.id = d.seccion_id JOIN apu a ON a.id = s.apu_id "
                + "WHERE a.presupuesto_id = " + origen.id() + " AND s.tipo = 'MATERIAL' ORDER BY d.id LIMIT 2)");

        long copia = copiar(origen, null);

        assertEquals(
                List.of("true|" + codigo + " (2)|7.654321|2025-03-04|2"),
                base.leer("SELECT concat_ws('|', (b.proyecto_id = " + copia + ")::text, i.codigo, i.precio_unitario, "
                        + "i.updated_at::date, count(*)) FROM apu_detalle d JOIN apu_seccion s ON s.id = d.seccion_id "
                        + "JOIN apu a ON a.id = s.apu_id JOIN presupuesto p ON p.id = a.presupuesto_id "
                        + "JOIN insumo i ON i.id = d.insumo_id JOIN base_insumos b ON b.id = i.base_id "
                        + "WHERE p.proyecto_id = " + copia + " AND i.descripcion = 'Otro material' "
                        + "GROUP BY b.proyecto_id, i.codigo, i.precio_unitario, i.updated_at"));
        assertFalse(base.contenidoDeProyecto(copia).stream().anyMatch(f -> f.contains("de su base: f")));
    }

    @Test
    void copiar_no_hace_mas_consultas_con_mas_apu() {
        Version tulcan = base.version(ProyectosSembrados.TULCAN, 1);
        Version recep = base.version(ProyectosSembrados.RECEP, 1);
        for (ContenidoCopia contenido : ContenidoCopia.values()) {
            var req = new CopiarProyectoRequest(null, contenido.name());
            long con298 =
                    ProyectosSembrados.consultas(fabrica, () -> copias.copiarEjemplo(tulcan.proyecto(), john, req));
            long con818 =
                    ProyectosSembrados.consultas(fabrica, () -> copias.copiarEjemplo(recep.proyecto(), john, req));
            assertEquals(con298, con818, "copiar " + contenido);
            assertTrue(con818 <= 30, "consultas de la copia: " + con818);
            assertEquals(
                    ProyectosSembrados.consultas(
                            fabrica, () -> copias.duplicar(tulcan.proyecto(), tulcan.usuarioId(), req)),
                    ProyectosSembrados.consultas(
                            fabrica, () -> copias.duplicar(recep.proyecto(), recep.usuarioId(), req)),
                    "duplicar " + contenido);
        }
    }

    /** El fallo llega en la última tabla, con todo lo demás ya escrito. */
    @Test
    void si_falla_a_mitad_no_queda_nada() {
        Version origen = base.version(ProyectosSembrados.LICO, 1);
        List<String> antes = cuentas();
        base.ejecutar("CREATE FUNCTION falla() RETURNS trigger LANGUAGE plpgsql AS "
                + "$$ BEGIN RAISE EXCEPTION 'fallo de prueba'; END $$");
        base.ejecutar("CREATE TRIGGER falla BEFORE INSERT ON actividad FOR EACH ROW EXECUTE FUNCTION falla()");
        try {
            assertThrows(RuntimeException.class, () -> copiar(origen, null));
            assertEquals(antes, cuentas());
        } finally {
            base.ejecutar("DROP FUNCTION falla() CASCADE");
        }
        copiar(origen, null);
    }

    private long copiar(Version origen, String nombre) {
        ProyectoResponse copia = copias.copiarEjemplo(origen.proyecto(), john, new CopiarProyectoRequest(nombre, null))
                .proyecto();
        return numero("SELECT id FROM proyecto WHERE public_id = '" + copia.id() + "'");
    }

    private long enlazados(long proyecto) {
        return numero("SELECT count(i.insumo_central_id) FROM insumo i JOIN base_insumos b ON b.id = i.base_id "
                + "WHERE b.proyecto_id = " + proyecto);
    }

    private List<String> totales(long proyecto) {
        return base.leer("SELECT total FROM presupuesto WHERE proyecto_id = " + proyecto + " ORDER BY version");
    }

    private List<String> cuentas() {
        return Stream.of(
                        "proyecto",
                        "parametros_proyecto",
                        "base_insumos",
                        "insumo",
                        "presupuesto",
                        "capitulo",
                        "apu",
                        "apu_seccion",
                        "apu_detalle",
                        "rubro",
                        "cronograma",
                        "actividad",
                        "log_actividad")
                .map(t -> t + "=" + numero("SELECT count(*) FROM " + t))
                .toList();
    }

    private long numero(String sql) {
        return Long.parseLong(base.leer(sql).getFirst());
    }
}
