package ec.uce.propuestas.presupuesto.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import ec.uce.propuestas.presupuesto.dto.PresupuestoVersionCrearRequest;
import ec.uce.propuestas.recalculo.RecalculoService;
import ec.uce.propuestas.support.ProyectosSembrados;
import ec.uce.propuestas.support.ProyectosSembrados.Version;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import jakarta.persistence.EntityManagerFactory;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Plan 054: la copia de una versión es igual fila a fila y no se deja columnas. */
@QuarkusTest
class CopiaDeVersionIT {

    /** Lo que decide {@code copiarVersion} al crear el presupuesto nuevo. */
    private static final Set<String> COLUMNAS_DE_PRESUPUESTO = Set.of(
            "id",
            "public_id",
            "proyecto_id",
            "version",
            "es_vigente",
            "origen_id",
            "notas",
            "porcentaje_indirecto",
            "total",
            "created_at",
            "updated_at");

    /** Cuelgan de una versión y no se copian: las exportaciones son de su versión y el resto está en desuso. */
    private static final Set<String> TABLAS_SIN_COPIAR = Set.of(
            "documento_exportacion",
            "cronograma_actividad",
            "presupuesto_rubro",
            "descuento_global_snapshot",
            "presupuesto_descuento_global");

    /** Contenido de una versión, con cada fila identificada por su clave y sin ids ni fechas de escritura. */
    private static final String CONTENIDO = """
            SELECT concat_ws(' | ', 'capitulo', c.item, padre.item, c.orden,
                             to_jsonb(c) - '{id,public_id,presupuesto_id,parent_id}'::text[])
            FROM capitulo c LEFT JOIN capitulo padre ON padre.id = c.parent_id WHERE c.presupuesto_id = :v
            UNION ALL
            SELECT concat_ws(' | ', 'apu', to_jsonb(a) - '{id,public_id,presupuesto_id,created_at,updated_at}'::text[])
            FROM apu a WHERE a.presupuesto_id = :v
            UNION ALL
            SELECT concat_ws(' | ', 'seccion', a.codigo, to_jsonb(s) - '{id,apu_id}'::text[])
            FROM apu_seccion s JOIN apu a ON a.id = s.apu_id WHERE a.presupuesto_id = :v
            UNION ALL
            SELECT concat_ws(' | ', 'detalle', a.codigo, s.tipo, to_jsonb(d) - '{id,public_id,seccion_id}'::text[])
            FROM apu_detalle d JOIN apu_seccion s ON s.id = d.seccion_id JOIN apu a ON a.id = s.apu_id
            WHERE a.presupuesto_id = :v
            UNION ALL
            SELECT concat_ws(' | ', 'rubro', c.item, a.codigo, a.presupuesto_id = c.presupuesto_id,
                             to_jsonb(r) - '{id,public_id,capitulo_id,apu_id}'::text[])
            FROM rubro r JOIN capitulo c ON c.id = r.capitulo_id JOIN apu a ON a.id = r.apu_id
            WHERE c.presupuesto_id = :v
            UNION ALL
            SELECT concat_ws(' | ', 'cronograma', to_jsonb(k) - '{id,public_id,presupuesto_id,updated_at}'::text[])
            FROM cronograma k WHERE k.presupuesto_id = :v
            UNION ALL
            SELECT concat_ws(' | ', 'actividad', r.item, a.codigo, a.presupuesto_id = k.presupuesto_id,
                             to_jsonb(t) - '{id,public_id,cronograma_id,rubro_id}'::text[])
            FROM actividad t JOIN cronograma k ON k.id = t.cronograma_id JOIN rubro r ON r.id = t.rubro_id
            JOIN apu a ON a.id = r.apu_id WHERE k.presupuesto_id = :v
            UNION ALL
            SELECT concat_ws(' | ', 'presupuesto', p.proyecto_id, p.porcentaje_indirecto, p.total)
            FROM presupuesto p WHERE p.id = :v
            ORDER BY 1
            """;

    @Inject
    DataSource ds;

    @Inject
    EntityManagerFactory fabrica;

    @Inject
    VersionadoService versionado;

    @Inject
    RecalculoService recalculo;

    ProyectosSembrados base;

    @BeforeEach
    void migrar() {
        base = ProyectosSembrados.migrar(ds);
    }

    /** Si falla por una columna nueva, decláralo en {@link CopiaDeVersion#TABLAS}: se copia, se asigna o se omite. */
    @Test
    void cada_columna_de_las_tablas_copiadas_esta_decidida() {
        for (CopiaDeVersion.Tabla t : CopiaDeVersion.TABLAS) {
            List<String> declaradas = Stream.of(t.copiadas(), t.asignadas().keySet(), t.sinCopiar())
                    .flatMap(c -> c.stream())
                    .sorted()
                    .toList();
            assertEquals(columnas(t.nombre()), declaradas, t.nombre());
        }
        assertEquals(
                columnas("presupuesto"),
                COLUMNAS_DE_PRESUPUESTO.stream().sorted().toList(),
                "presupuesto");
    }

    @Test
    void cada_tabla_que_cuelga_de_una_version_esta_decidida() {
        Set<String> copiadas =
                CopiaDeVersion.TABLAS.stream().map(t -> t.nombre()).collect(Collectors.toCollection(TreeSet::new));
        copiadas.add("presupuesto");
        Set<String> conocidas = new TreeSet<>(copiadas);
        conocidas.addAll(TABLAS_SIN_COPIAR);
        String padres = copiadas.stream().map(t -> "'" + t + "'").collect(Collectors.joining(", "));
        assertEquals(
                conocidas,
                new TreeSet<>(base.leer("SELECT DISTINCT conrelid::regclass::text FROM pg_constraint "
                        + "WHERE contype = 'f' AND confrelid::regclass::text IN (" + padres + ")")));
    }

    @Test
    void la_copia_es_igual_fila_a_fila_y_el_origen_no_cambia() {
        llenarLoQueLosProyectosNoUsan();
        for (Version origen : List.of(
                base.version(ProyectosSembrados.LICO, 1),
                base.version(ProyectosSembrados.LICO, 2),
                base.version(ProyectosSembrados.TULCAN, 1),
                base.version(ProyectosSembrados.RECEP, 1))) {
            QuarkusTransaction.requiringNew().run(() -> recalculo.recalcularHmProyecto(origen.proyectoId()));
            List<String> antes = contenido(origen.id());

            long copia = copiar(origen);

            assertNotEquals(origen.id(), copia);
            assertEquals(antes, contenido(copia), origen.toString());
            assertEquals(antes, contenido(origen.id()), "el origen cambió: " + origen);
        }
    }

    /** Con el origen ya recalculado, como lo deja la aplicación al arrancar; si no, la copia corrige importes. */
    @Test
    void copiar_no_hace_mas_consultas_con_mas_apu() {
        llenarLoQueLosProyectosNoUsan();
        Version tulcan = base.version(ProyectosSembrados.TULCAN, 1);
        Version recep = base.version(ProyectosSembrados.RECEP, 1);
        for (Version v : List.of(tulcan, recep)) {
            QuarkusTransaction.requiringNew().run(() -> recalculo.recalcularHmProyecto(v.proyectoId()));
        }
        long con298 = ProyectosSembrados.consultas(fabrica, () -> copiar(tulcan));
        long con818 = ProyectosSembrados.consultas(fabrica, () -> copiar(recep));
        assertEquals(con298, con818);
        assertTrue(con818 <= 50, "consultas de la copia: " + con818);
    }

    /** Valores distintos de los de fábrica en las columnas que los proyectos sembrados dejan vacías. */
    private void llenarLoQueLosProyectosNoUsan() {
        base.ejecutar("UPDATE parametros_proyecto SET ci_individual_habilitado = true, redondeo_costo_fila = NULL, "
                + "redondeo_precio_unitario = 4");
        base.ejecutar("UPDATE presupuesto SET porcentaje_indirecto = 0.1234");
        base.ejecutar("UPDATE apu SET especificacion_tecnica = 'Según plano ' || codigo WHERE id % 3 = 0");
        base.ejecutar("UPDATE apu SET porcentaje_indirecto = 0.1111 WHERE id % 5 = 0");
        base.ejecutar("UPDATE apu SET porcentaje_herramienta_menor = 0.077777 WHERE id % 7 = 0");
        base.ejecutar(
                "UPDATE cronograma SET total_general_revisado = 12.345678, fecha_revision = now() - interval '3 days', "
                        + "presupuesto_fingerprint_revisado = repeat('a', 64)");
        base.ejecutar("INSERT INTO apu (presupuesto_id, codigo, descripcion, unidad) "
                + "SELECT id, 'SIN-RUBRO', 'APU sin rubro', 'u' FROM presupuesto");
        base.ejecutar("INSERT INTO apu_seccion (apu_id, tipo, orden) SELECT a.id, s.tipo, s.orden FROM apu a, "
                + "(VALUES ('EQUIPO', 0), ('MANO_OBRA', 1), ('MATERIAL', 2), ('TRANSPORTE', 3)) s (tipo, orden) "
                + "WHERE a.codigo = 'SIN-RUBRO'");
    }

    private long copiar(Version origen) {
        String nueva = versionado
                .copiarVersion(
                        origen.proyecto(),
                        origen.publicId(),
                        new PresupuestoVersionCrearRequest(origen.publicId(), "copia"),
                        origen.usuarioId())
                .presupuestoId()
                .toString();
        return Long.parseLong(base.leer("SELECT id FROM presupuesto WHERE public_id = '" + nueva + "'")
                .getFirst());
    }

    private List<String> contenido(long version) {
        return base.leer(CONTENIDO.replace(":v", Long.toString(version)));
    }

    private List<String> columnas(String tabla) {
        return base
                .leer("SELECT column_name FROM information_schema.columns WHERE table_schema = 'public' "
                        + "AND table_name = '" + tabla + "'")
                .stream()
                .sorted()
                .toList();
    }
}
