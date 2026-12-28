package ec.uce.propuestas.schema;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import ec.uce.propuestas.recalculo.RecalculoService;
import ec.uce.propuestas.support.CopiaDelGenerador;
import ec.uce.propuestas.support.CuentasDePrueba;
import ec.uce.propuestas.support.ProyectosSembrados;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Plan 060: cada insumo de un ejemplo queda enlazado con el de la base central de su documento. */
@QuarkusTest
class EjemplosYBaseCentralIT {

    /** Insumo del ejemplo {@code i} y, si lo tiene, su insumo central {@code c}. */
    private static final String ENLACES = "FROM insumo i JOIN base_insumos b ON b.id = i.base_id "
            + "JOIN proyecto y ON y.id = b.proyecto_id LEFT JOIN insumo c ON c.id = i.insumo_central_id "
            + "LEFT JOIN base_insumos d ON d.id = c.base_id ";

    private static final Map<String, List<String>> TOTALES = new LinkedHashMap<>();

    static {
        TOTALES.put(ProyectosSembrados.TULCAN, List.of("395115.315500"));
        TOTALES.put(ProyectosSembrados.LICO, List.of("603591.860000", "567376.320000"));
        TOTALES.put(ProyectosSembrados.RECEP, List.of("3299999.905614"));
    }

    @Inject
    DataSource ds;

    @Inject
    RecalculoService recalculo;

    private ProyectosSembrados conEjemplos() {
        ProyectosSembrados base = ProyectosSembrados.vacia(ds);
        CuentasDePrueba.crear(ds);
        base.cargarCatalogo();
        base.cargarEjemplos(ProyectosSembrados.ADMIN);
        return base;
    }

    @Test
    void sin_el_catalogo_no_se_carga_ningun_ejemplo_y_dice_que_falta() {
        ProyectosSembrados base = ProyectosSembrados.vacia(ds);
        CuentasDePrueba.crear(ds);

        String error = assertThrows(IllegalStateException.class, () -> base.cargarEjemplos(ProyectosSembrados.ADMIN))
                .getMessage();

        assertTrue(error.contains("CMT-2023: falta su base central. Ejecute antes scripts/cargar-catalogo.sh"), error);
        assertEquals(List.of("0"), base.leer("SELECT count(*) FROM proyecto"));
    }

    @Test
    void cada_insumo_es_el_de_su_base_central_y_ninguna_fila_fija_el_precio() {
        ProyectosSembrados base = conEjemplos();

        assertEquals(
                List.of(
                        "CMT-2023|621|621|Centro Médico Tulcán (COTO-CSB-TU-2025-001, IESS)",
                        "LICO-UPEC-2026-004|26|25|Cubiertas UPEC (LICO-UPEC-2026-004)",
                        "RE-CEP-UPEC-2025-014|611|607|Estancia académica UPEC (RE-CEP-UPEC-2025-014)"),
                base.leer("SELECT concat_ws('|', y.codigo, count(*), count(c.id), string_agg(DISTINCT d.nombre, '+')) "
                        + ENLACES + "GROUP BY y.id, y.codigo ORDER BY y.id"));
        assertEquals(
                List.of(),
                base.leer("SELECT i.codigo " + ENLACES + "WHERE c.id IS NOT NULL AND (i.codigo, i.tipo, "
                        + "i.precio_unitario, i.updated_at) IS DISTINCT FROM (c.codigo, c.tipo, "
                        + "c.precio_unitario, c.updated_at)"));
        // El ejemplo queda como el documento publicado; la escritura se corrige solo en la base central (plan 062).
        assertEquals(
                List.of("CMT-2023|147", "LICO-UPEC-2026-004|18", "RE-CEP-UPEC-2025-014|121"),
                base.leer("SELECT concat_ws('|', y.codigo, count(*)) " + ENLACES
                        + "WHERE (i.descripcion, i.unidad) IS DISTINCT FROM (c.descripcion, c.unidad) "
                        + "AND c.id IS NOT NULL GROUP BY y.id, y.codigo ORDER BY y.id"));
        // Los que no son insumos publicados: una herramienta menor escrita como equipo y cuatro montos deducidos.
        assertEquals(
                List.of("EQ-0005", "MAT-0329", "MAT-0483", "MAT-0484", "MAT-0485"),
                base.leer("SELECT i.codigo " + ENLACES + "WHERE c.id IS NULL ORDER BY i.codigo"));
        assertEquals(
                List.of("0"),
                base.leer("SELECT count(*) FROM apu_detalle WHERE NOT es_herramienta_menor "
                        + "AND coalesce(tarifa_jornal, precio_unitario_tarifa) IS NOT NULL"));
        assertEquals(
                List.of(),
                base.leer("SELECT i.codigo " + ENLACES
                        + "WHERE NOT EXISTS (SELECT 1 FROM apu_detalle x WHERE x.insumo_id = i.id)"),
                "insumos que no usa ninguna fila");
    }

    /** Con el catálogo ya cargado, intercambiar dos números uniría el peón del ejemplo con el maestro de la base. */
    @Test
    void si_dos_insumos_intercambian_su_numero_el_ejemplo_no_se_carga(@TempDir Path carpeta) throws Exception {
        ProyectosSembrados base = ProyectosSembrados.vacia(ds);
        CuentasDePrueba.crear(ds);
        base.cargarCatalogo();
        CopiaDelGenerador copia = CopiaDelGenerador.en(carpeta);
        copia.cambiar("datos/01-cmt-2023/insumos.csv", "\n1,MO-001,", "\n0,MO-001,");
        copia.cambiar("datos/01-cmt-2023/insumos.csv", "\n2,MO-002,", "\n1,MO-002,");
        copia.cambiar("datos/01-cmt-2023/insumos.csv", "\n0,MO-001,", "\n2,MO-001,");
        assertEquals("", copia.generar());

        String error = assertThrows(
                        IllegalStateException.class,
                        () -> base.cargarEjemplos(copia.semillas(), ProyectosSembrados.ADMIN))
                .getMessage();

        assertTrue(
                error.contains("CMT-2023: los números de insumo no son los de su base central; "
                        + "enlazaría MO-002 con MO-001, MO-001 con MO-002"),
                error);
        assertEquals(List.of("0"), base.leer("SELECT count(*) FROM proyecto"));
    }

    /** Se estropean los precios del ejemplo y se traen los de la base central: así se sabe que el total sale de ella. */
    @Test
    void recalcular_con_los_precios_de_la_base_central_da_el_total_publicado() {
        ProyectosSembrados base = conEjemplos();
        for (var ejemplo : TOTALES.entrySet()) {
            long proyecto =
                    Long.parseLong(base.leer("SELECT id FROM proyecto WHERE codigo = '" + ejemplo.getKey() + "'")
                            .getFirst());
            List<String> apus = apus(base, proyecto);
            assertEquals(ejemplo.getValue(), totales(base, proyecto), ejemplo.getKey());

            base.ejecutar("UPDATE insumo SET precio_unitario = precio_unitario * 2 WHERE insumo_central_id IS NOT NULL "
                    + "AND base_id = (SELECT id FROM base_insumos WHERE proyecto_id = " + proyecto + ")");
            recalcular(proyecto);
            assertNotEquals(ejemplo.getValue(), totales(base, proyecto), ejemplo.getKey());

            base.ejecutar("UPDATE insumo i SET precio_unitario = c.precio_unitario FROM insumo c "
                    + "WHERE c.id = i.insumo_central_id "
                    + "AND i.base_id = (SELECT id FROM base_insumos WHERE proyecto_id = " + proyecto + ")");
            recalcular(proyecto);
            assertEquals(ejemplo.getValue(), totales(base, proyecto), ejemplo.getKey());
            assertEquals(apus, apus(base, proyecto), ejemplo.getKey());
        }
    }

    @Test
    void el_enlace_solo_admite_un_insumo_central_y_se_vacia_si_se_borra() {
        ProyectosSembrados base = conEjemplos();
        String deLico = "(SELECT i.id FROM insumo i JOIN base_insumos b ON b.id = i.base_id JOIN proyecto y "
                + "ON y.id = b.proyecto_id WHERE y.codigo = 'LICO-UPEC-2026-004' AND i.codigo = 'EQ-0001')";
        String deUnProyecto = "(SELECT i.id FROM insumo i JOIN base_insumos b ON b.id = i.base_id JOIN proyecto y "
                + "ON y.id = b.proyecto_id WHERE y.codigo = 'CMT-2023' LIMIT 1)";

        String error = assertThrows(
                        IllegalStateException.class,
                        () -> base.ejecutar(
                                "UPDATE insumo SET insumo_central_id = " + deUnProyecto + " WHERE id = " + deLico))
                .getMessage();
        assertTrue(error.contains("debe ser un insumo de una base CENTRAL"), error);
        assertThrows(
                IllegalStateException.class,
                () -> base.ejecutar("INSERT INTO insumo (base_id, codigo, tipo, descripcion, unidad, precio_unitario, "
                        + "insumo_central_id) SELECT base_id, 'X', tipo, descripcion, unidad, precio_unitario, "
                        + deUnProyecto + " FROM insumo WHERE id = " + deLico));

        base.ejecutar("DELETE FROM base_insumos WHERE public_id = '0192f6c4-7c8a-7abc-8102-010000000001'");
        assertEquals(
                List.of("26|0"),
                base.leer("SELECT concat_ws('|', count(*), count(i.insumo_central_id)) " + ENLACES
                        + "WHERE y.codigo = 'LICO-UPEC-2026-004'"));
        assertEquals(List.of("4.850000"), base.leer("SELECT precio_unitario FROM insumo WHERE id = " + deLico));
    }

    private void recalcular(long proyecto) {
        QuarkusTransaction.requiringNew().timeout(300).run(() -> recalculo.recalcularHmProyecto(proyecto));
    }

    private static List<String> totales(ProyectosSembrados base, long proyecto) {
        return base.leer("SELECT total FROM presupuesto WHERE proyecto_id = " + proyecto + " ORDER BY version");
    }

    private static List<String> apus(ProyectosSembrados base, long proyecto) {
        return base.leer(
                "SELECT concat_ws('|', p.version, a.codigo, a.costo_directo, a.costo_indirecto, a.costo_total, "
                        + "a.precio_unitario) FROM apu a JOIN presupuesto p ON p.id = a.presupuesto_id WHERE p.proyecto_id = "
                        + proyecto + " ORDER BY a.id");
    }
}
