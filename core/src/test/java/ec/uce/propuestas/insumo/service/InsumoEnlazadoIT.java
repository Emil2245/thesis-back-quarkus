package ec.uce.propuestas.insumo.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import ec.uce.propuestas.apu.dto.ApuCrearRequest;
import ec.uce.propuestas.apu.service.ApuCrudService;
import ec.uce.propuestas.common.ErrorPayload;
import ec.uce.propuestas.common.ProblemaException;
import ec.uce.propuestas.insumo.dto.CopiarBaseRequest;
import ec.uce.propuestas.insumo.dto.InsumoEditarRequest;
import ec.uce.propuestas.insumo.dto.UsarPrecio;
import ec.uce.propuestas.insumo.entity.Insumo;
import ec.uce.propuestas.insumo.entity.TipoInsumo;
import ec.uce.propuestas.motor.SeccionTipo;
import ec.uce.propuestas.plantilla.service.ReferenciaInsumo;
import ec.uce.propuestas.plantilla.service.ResolverInsumoPlantillaService;
import ec.uce.propuestas.proyecto.ejemplo.CopiaProyectoService;
import ec.uce.propuestas.proyecto.ejemplo.CopiarProyectoRequest;
import ec.uce.propuestas.support.CuentasDePrueba;
import ec.uce.propuestas.support.ProyectosSembrados;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Plan 060: un insumo del proyecto se reconoce por el central del que se copió, y conserva la fecha de su precio. */
@QuarkusTest
class InsumoEnlazadoIT {

    private static final String TULCAN = "0192f6c4-7c8a-7abc-8101-010000000001";
    private static final String LICO = "0192f6c4-7c8a-7abc-8102-010000000001";
    private static final String RECEP = "0192f6c4-7c8a-7abc-8103-010000000001";
    private static final String PLANTILLA = "0192f6c4-7c8a-7abc-8201-126bdbfbc6af";
    private static final String FECHA_DE_TULCAN = "2025-05-15";

    @Inject
    DataSource ds;

    @Inject
    CopiaProyectoService copias;

    @Inject
    ResolverInsumoProyectoService elegidos;

    @Inject
    ResolverInsumoPlantillaService plantillas;

    @Inject
    InsumoCrudService insumos;

    @Inject
    CopiaBaseService bases;

    @Inject
    ApuCrudService apus;

    ProyectosSembrados base;
    long john;

    @BeforeEach
    void cargar() {
        base = ProyectosSembrados.vacia(ds);
        CuentasDePrueba.crear(ds);
        base.cargarCatalogo();
        john = numero("SELECT id FROM usuario WHERE email = '" + CuentasDePrueba.JOHN + "'");
    }

    /** Como hará la ortografía: cambia el texto de todos los centrales y las plantillas lo nombran ya corregido. */
    @Test
    void corregir_el_texto_de_la_base_central_no_repite_insumos_en_las_copias() {
        base.cargarEjemplos(ProyectosSembrados.ADMIN);
        for (String codigo : List.of(ProyectosSembrados.TULCAN, ProyectosSembrados.LICO, ProyectosSembrados.RECEP)) {
            long copia = copiar(codigo);
            List<String> antes = base.leer("SELECT to_jsonb(i)::text " + delProyecto(copia) + "ORDER BY i.id");
            base.ejecutar("UPDATE insumo SET descripcion = descripcion || ' (corregido)' WHERE base_id IN "
                    + "(SELECT id FROM base_insumos WHERE tipo = 'CENTRAL')");

            List<String> esperados = base.leer("SELECT i.id " + delProyecto(copia)
                    + "AND i.insumo_central_id IS NOT NULL ORDER BY i.insumo_central_id");
            assertNotEquals(0, esperados.size());
            assertEquals(esperados, resolverSusCentrales(copia), codigo);
            // El enlace basta: tampoco hace falta que la base central siga a la vista.
            base.ejecutar("UPDATE base_insumos SET archivada = true WHERE tipo = 'CENTRAL'");
            assertEquals(esperados, resolverSusCentrales(copia), codigo);
            base.ejecutar("UPDATE base_insumos SET archivada = false");
            assertEquals(
                    antes,
                    base.leer("SELECT to_jsonb(i)::text " + delProyecto(copia) + "ORDER BY i.id"),
                    "corregir la base central cambió la copia de " + codigo);
        }
    }

    /** Lo que usa una plantilla que nombra, con su texto de ahora, cada central del que se copió el proyecto. */
    private List<String> resolverSusCentrales(long proyecto) {
        return QuarkusTransaction.requiringNew().timeout(120).call(() -> {
            List<Insumo> centrales = Insumo.list(
                    "id in (select i.insumoCentralId from Insumo i, BaseInsumos b where b.id = i.baseId "
                            + "and b.proyectoId = ?1) order by id",
                    proyecto);
            List<ReferenciaInsumo> referencias = centrales.stream()
                    .map(c -> new ReferenciaInsumo(c.codigo, c.descripcion, c.unidad))
                    .toList();
            var delProyecto = plantillas.leerInsumos(proyecto, referencias);
            List<String> usados = new ArrayList<>();
            for (int i = 0; i < centrales.size(); i++) {
                var r = plantillas.resolver(
                        referencias.get(i),
                        SeccionTipo.valueOf(centrales.get(i).tipo.name()),
                        delProyecto);
                usados.add(
                        !r.advertencias().isEmpty()
                                ? r.advertencias().getFirst().motivo()
                                : "" + r.insumoProyecto().orElseThrow().id);
            }
            return usados;
        });
    }

    @Test
    void al_elegir_el_central_corregido_se_usa_el_que_ya_estaba() {
        long proyecto = proyectoVacio();
        long suyo = elegir(proyecto, "MO-002");
        central("descripcion = 'Peón de obra (EO E2)'", "MO-002");

        assertEquals(suyo, elegir(proyecto, "MO-002"));
        assertEquals(List.of("MO-002|Peón (EO E2)|h|true"), delProyectoVacio(proyecto));
    }

    /** Un cambio que no hace de él otro insumo, como una tilde, conserva el enlace. */
    @Test
    void el_que_el_usuario_convirtio_en_otro_ya_no_se_reconoce() {
        long proyecto = proyectoVacio();
        long cemento = elegir(proyecto, "MA-003");
        String descripcion = base.leer("SELECT descripcion FROM insumo WHERE id = " + cemento)
                .getFirst();
        String unidad =
                base.leer("SELECT unidad FROM insumo WHERE id = " + cemento).getFirst();

        editar(proyecto, cemento, descripcion.toUpperCase(), unidad, null);
        assertEquals(cemento, elegir(proyecto, "MA-003"));

        editar(proyecto, cemento, descripcion, "camión", null);
        assertEquals(List.of("false"), enlazado(cemento));
        long otro = elegir(proyecto, "MA-003");
        assertNotEquals(cemento, otro);
        assertEquals(List.of("MA-003 (2)"), base.leer("SELECT codigo FROM insumo WHERE id = " + otro));

        editar(proyecto, otro, "Arena de río", unidad, null);
        assertEquals(List.of("false"), enlazado(otro));
        assertNotEquals(otro, elegir(proyecto, "MA-003"));
    }

    /** Aquí el enlace sigue, porque quien cambió fue el central; con otra unidad el precio ya no es comparable. */
    @Test
    void si_el_central_cambia_de_unidad_se_copia_de_nuevo() {
        long proyecto = proyectoVacio();
        long suyo = elegir(proyecto, "MA-003");
        central("unidad = 'camión'", "MA-003");

        assertNotEquals(suyo, elegir(proyecto, "MA-003"));
        assertEquals(List.of("true"), enlazado(suyo));
    }

    /**
     * Plan 066: el código no identifica a un insumo. Con otro en el proyecto, en la base central o en los dos se le
     * reconoce al elegirlo, al aplicar una plantilla de la biblioteca, al copiar la base y al copiar el ejemplo.
     */
    @Test
    void cambiar_el_codigo_no_rompe_el_enlace_con_la_base_central() {
        long proyecto = proyectoVacio();
        long presupuesto = numero("INSERT INTO presupuesto (proyecto_id, version, es_vigente) VALUES (" + proyecto
                + ", 1, true) RETURNING id");
        ApuCrearRequest deBiblioteca = new ApuCrearRequest(null, "Desde plantilla", "u", UUID.fromString(PLANTILLA));
        assertTrue(apus.crear(presupuesto, deBiblioteca, john).advertencias().isEmpty());
        List<String> usados =
                base.leer("SELECT i.codigo || '|' || i.insumo_central_id " + delProyecto(proyecto) + "ORDER BY i.id");
        assertEquals(2, usados.size());
        String filas = "SELECT d.insumo_id FROM apu_detalle d WHERE d.insumo_id IS NOT NULL ORDER BY d.id";
        List<String> deAntes = base.leer(filas);

        for (int i = 0; i < 2; i++) {
            String[] usado = usados.get(i).split("\\|");
            long suyo = numero("SELECT i.id " + delProyecto(proyecto) + "AND i.codigo = '" + usado[0] + "'");
            // Uno cambia en el proyecto y el otro, en la base central.
            renombrar(i == 0 ? suyo : Long.parseLong(usado[1]), "PROPIO-" + i);
            assertEquals(List.of("true"), enlazado(suyo));
        }

        assertTrue(apus.crear(presupuesto, deBiblioteca, john).advertencias().isEmpty());
        assertEquals(Stream.concat(deAntes.stream(), deAntes.stream()).toList(), base.leer(filas));
        var copiada = bases.copiar(
                new CopiarBaseRequest("CENTRAL", UUID.fromString(TULCAN), publico("proyecto", proyecto)), john);
        assertEquals("619 2", copiada.copiados() + " " + copiada.omitidos().size());
    }

    /** El precio vigente llega por el enlace: da igual que el código cambiara en el ejemplo o en la base central. */
    @Test
    void la_copia_de_un_ejemplo_toma_el_precio_vigente_aunque_cambie_el_codigo() {
        base.cargarEjemplos(ProyectosSembrados.ADMIN);
        long ejemplo = numero("SELECT id FROM proyecto WHERE codigo = '" + ProyectosSembrados.TULCAN + "'");
        long suyo = numero("SELECT i.id " + delProyecto(ejemplo) + "AND i.codigo = 'MO-002'");
        long central = numero("SELECT insumo_central_id FROM insumo WHERE id = " + suyo);
        renombrar(suyo, "PEON-1");
        renombrar(central, "PEON-2");
        base.ejecutar("UPDATE insumo SET precio_unitario = 9.99, updated_at = now() WHERE id = " + central);

        long copia = copiar(ProyectosSembrados.TULCAN);

        assertEquals(
                List.of("PEON-1|9.990000"),
                base.leer("SELECT i.codigo || '|' || i.precio_unitario " + delProyecto(copia)
                        + "AND i.insumo_central_id = " + central));
    }

    /** Con otro tipo es otro insumo: pierde el enlace y el central se vuelve a traer aparte. */
    @Test
    void al_cambiarle_el_tipo_deja_de_ser_el_de_la_base_central() {
        long proyecto = proyectoVacio();
        long suyo = elegir(proyecto, "MA-003");

        cambiar(suyo, null, TipoInsumo.TRANSPORTE);

        assertEquals(List.of("false"), enlazado(suyo));
        long otro = elegir(proyecto, "MA-003");
        assertEquals(
                List.of("MATERIAL|MA-003 (2)"),
                base.leer("SELECT tipo || '|' || codigo FROM insumo WHERE id = " + otro));
    }

    @Test
    void un_central_no_cambia_de_tipo_si_la_biblioteca_lo_usa() {
        long usado =
                numero("SELECT i.id FROM insumo i WHERE i.base_id = (SELECT id FROM base_insumos WHERE public_id = '"
                        + TULCAN + "') AND EXISTS (SELECT 1 FROM plantilla_apu p WHERE p.public_id = '" + PLANTILLA
                        + "' AND p.snapshot_secciones::text LIKE '%' || i.public_id || '%') ORDER BY i.id LIMIT 1");
        long plantillasQueLoUsan = numero("SELECT count(*) FROM plantilla_apu WHERE snapshot_secciones::text LIKE '%"
                + publico("insumo", usado) + "%'");

        var e = assertThrows(ProblemaException.class, () -> cambiar(usado, null, TipoInsumo.TRANSPORTE));

        ErrorPayload error = (ErrorPayload) e.getResponse().getEntity();
        assertEquals("insumo-en-uso", error.codigo());
        assertTrue(error.mensaje().contains("se usa en " + plantillasQueLoUsan + " plantilla"), error.mensaje());

        long sinUso =
                numero("SELECT i.id FROM insumo i JOIN base_insumos b ON b.id = i.base_id WHERE b.tipo = 'CENTRAL' "
                        + "AND i.tipo = 'MATERIAL' AND NOT EXISTS (SELECT 1 FROM plantilla_apu p WHERE "
                        + "p.snapshot_secciones::text LIKE '%' || i.public_id || '%') ORDER BY i.id LIMIT 1");
        cambiar(sinUso, null, TipoInsumo.TRANSPORTE);
        assertEquals(List.of("TRANSPORTE"), base.leer("SELECT tipo FROM insumo WHERE id = " + sinUso));
    }

    /**
     * La plantilla toma el central que nombra. Si ese se borró o su base está archivada, toma por su texto otro igual,
     * de otra base central o de una personal, y entonces es ese el que no puede cambiar de tipo.
     */
    @Test
    void uno_igual_en_otra_base_solo_esta_en_uso_si_falta_el_que_nombra_la_plantilla() {
        long nombrado = numero("SELECT id " + deTulcan("MO-002"));
        String plantillasQueLoUsan = "se usa en "
                + numero("SELECT count(*) FROM plantilla_apu WHERE snapshot_secciones::text LIKE '%"
                        + publico("insumo", nombrado) + "%'")
                + " plantilla";
        long personal = numero("INSERT INTO base_insumos (tipo, usuario_id, nombre) VALUES ('PERSONAL', " + john
                + ", 'Mis precios') RETURNING id");
        long otraCentral = numero("SELECT id FROM base_insumos WHERE public_id = '" + LICO + "'");

        for (long otraBase : List.of(personal, otraCentral)) {
            long igual =
                    numero("INSERT INTO insumo (base_id, codigo, tipo, descripcion, unidad, precio_unitario) SELECT "
                            + otraBase + ", codigo, tipo, descripcion, unidad, 9 " + deTulcan("MO-002")
                            + " RETURNING id");
            String archivar = " WHERE public_id = '" + TULCAN + "'";
            base.ejecutar("UPDATE base_insumos SET archivada = true" + archivar);
            assertTrue(enUso(igual).contains(plantillasQueLoUsan), enUso(igual));

            base.ejecutar("UPDATE base_insumos SET archivada = false" + archivar);
            cambiar(igual, null, TipoInsumo.TRANSPORTE);
            assertEquals(List.of("TRANSPORTE"), base.leer("SELECT tipo FROM insumo WHERE id = " + igual));
            base.ejecutar("UPDATE insumo SET tipo = 'MANO_OBRA' WHERE id = " + igual);
        }
        base.ejecutar("DELETE FROM insumo WHERE id = " + nombrado);
        // Las bases centrales van antes que las personales.
        assertTrue(enUso(numero("SELECT id FROM insumo WHERE codigo = 'MO-002' AND base_id = " + otraCentral))
                .contains(plantillasQueLoUsan));
        cambiar(
                numero("SELECT id FROM insumo WHERE codigo = 'MO-002' AND base_id = " + personal),
                null,
                TipoInsumo.TRANSPORTE);
    }

    private String enUso(long insumo) {
        var e = assertThrows(ProblemaException.class, () -> cambiar(insumo, null, TipoInsumo.TRANSPORTE));
        return ((ErrorPayload) e.getResponse().getEntity()).mensaje();
    }

    @Test
    void lo_que_se_trae_de_una_base_central_llega_enlazado_y_con_la_fecha_de_su_precio() {
        long conPlantilla = proyectoVacio();
        long presupuesto = numero("INSERT INTO presupuesto (proyecto_id, version, es_vigente) VALUES (" + conPlantilla
                + ", 1, true) RETURNING id");
        apus.crear(presupuesto, new ApuCrearRequest(null, "Desde plantilla", "u", UUID.fromString(PLANTILLA)), john);
        assertEquals(List.of("2|2|" + FECHA_DE_TULCAN), enlacesYFechas(conPlantilla));

        long conBase = proyectoVacio();
        bases.copiar(new CopiarBaseRequest("CENTRAL", UUID.fromString(TULCAN), publico("proyecto", conBase)), john);
        assertEquals(List.of("621|621|" + FECHA_DE_TULCAN), enlacesYFechas(conBase));

        long deOtroProyecto = proyectoVacio();
        bases.copiar(
                new CopiarBaseRequest("PROYECTO", publico("proyecto", conBase), publico("proyecto", deOtroProyecto)),
                john);
        assertEquals(List.of("621|621|" + FECHA_DE_TULCAN), enlacesYFechas(deOtroProyecto));

        long elegido = proyectoVacio();
        elegir(elegido, "MO-002");
        assertEquals(List.of("1|1|" + FECHA_DE_TULCAN), enlacesYFechas(elegido));
    }

    @Test
    void la_fecha_solo_cambia_si_cambia_el_precio() {
        long proyecto = proyectoVacio();
        long peon = elegir(proyecto, "MO-002");

        editar(proyecto, peon, "Peón (EO E2)", "h", null);
        editar(proyecto, peon, "Peón de albañilería", "h", null);
        assertEquals(List.of(FECHA_DE_TULCAN), fecha(peon));

        editar(proyecto, peon, "Peón de albañilería", "h", new BigDecimal("4.99"));
        assertEquals(base.leer("SELECT (now() AT TIME ZONE 'America/Guayaquil')::date"), fecha(peon));
    }

    /** Un precio de la base de cubiertas no hereda la fecha de la de Tulcán, que es la más antigua. */
    @Test
    void cada_base_da_su_propia_fecha() {
        long proyecto = proyectoVacio();
        bases.copiar(new CopiarBaseRequest("CENTRAL", UUID.fromString(LICO), publico("proyecto", proyecto)), john);
        assertEquals(List.of("25|25|2026-10-20"), enlacesYFechas(proyecto));
    }

    /**
     * Las dos bases de la UPEC numeran desde EQ-0001 y sus 25 códigos comunes son de insumos distintos: el segundo
     * entra con un código derivado. El albañil es el mismo con otro código, así que no se repite; el agua y la amoladora
     * están dos veces en la primera, con dos precios, y entran. Repetir la copia no añade nada (plan 061).
     */
    @Test
    void dos_bases_centrales_con_los_mismos_codigos_entran_sin_perder_ninguno() {
        long proyecto = proyectoVacio();
        UUID destino = publico("proyecto", proyecto);
        var primera = bases.copiar(new CopiarBaseRequest("CENTRAL", UUID.fromString(LICO), destino), john);
        var segunda = bases.copiar(new CopiarBaseRequest("CENTRAL", UUID.fromString(RECEP), destino), john);

        assertEquals(
                "25 [] 606 [MO-0008]",
                primera.copiados() + " " + primera.omitidos() + " " + segunda.copiados() + " " + segunda.omitidos());
        String derivado = "i.codigo LIKE '% (2)'";
        assertEquals(
                List.of("631|631|25"),
                base.leer("SELECT concat_ws('|', count(*), count(DISTINCT i.insumo_central_id), "
                        + "count(*) FILTER (WHERE " + derivado + ")) " + delProyecto(proyecto)));
        // Cada uno conserva los datos y el precio del suyo; solo cambia el código de los derivados.
        assertEquals(
                List.of("0"),
                base.leer(
                        "SELECT count(*) FROM insumo i JOIN base_insumos b ON b.id = i.base_id "
                                + "JOIN insumo c ON c.id = i.insumo_central_id WHERE b.proyecto_id = " + proyecto
                                + " AND (i.tipo, i.descripcion, i.unidad, i.precio_unitario, i.updated_at, replace(i.codigo, ' (2)', '')) "
                                + "IS DISTINCT FROM (c.tipo, c.descripcion, c.unidad, c.precio_unitario, c.updated_at, c.codigo)"));

        for (String otraVez : List.of(LICO, RECEP)) {
            var repetida = bases.copiar(new CopiarBaseRequest("CENTRAL", UUID.fromString(otraVez), destino), john);
            assertEquals(0, repetida.copiados());
            assertEquals(otraVez.equals(LICO) ? 25 : 607, repetida.omitidos().size());
        }
        // Lo que se copia a otro proyecto llega con sus códigos, sin derivar de nuevo.
        long tercero = proyectoVacio();
        bases.copiar(new CopiarBaseRequest("PROYECTO", destino, publico("proyecto", tercero)), john);
        assertEquals(codigos(proyecto), codigos(tercero));
    }

    /** Tulcán y la estancia tienen 17 insumos iguales con otro código y otro precio: se quedan los del proyecto. */
    @Test
    void lo_que_ya_estaba_con_otro_codigo_no_se_repite_al_copiar_otra_base() {
        long proyecto = proyectoVacio();
        UUID destino = publico("proyecto", proyecto);
        bases.copiar(new CopiarBaseRequest("CENTRAL", UUID.fromString(TULCAN), destino), john);
        String filas = "SELECT to_jsonb(i)::text " + delProyecto(proyecto) + "ORDER BY i.id LIMIT 621";
        List<String> deTulcan = base.leer(filas);

        var r = bases.copiar(new CopiarBaseRequest("CENTRAL", UUID.fromString(RECEP), destino), john);

        assertEquals(
                "590 17 17",
                r.copiados() + " " + r.omitidos().size() + " "
                        + r.omitidosConOtroCodigo().size());
        assertEquals(deTulcan, base.leer(filas));
        assertEquals(List.of("1211"), base.leer("SELECT count(*) " + delProyecto(proyecto)));
    }

    /**
     * Cubiertas trae dos aguas y dos amoladoras, con su precio, y Tulcán una de cada: entran las dos. Con tres en el
     * proyecto, la única de la estancia tampoco se confunde con ninguna.
     */
    @Test
    void las_tres_bases_centrales_entran_sin_perder_un_precio() {
        long proyecto = proyectoVacio();
        UUID destino = publico("proyecto", proyecto);
        List<String> resultado = new ArrayList<>();
        for (int vuelta = 0; vuelta < 2; vuelta++) {
            for (String central : List.of(TULCAN, LICO, RECEP)) {
                var r = bases.copiar(new CopiarBaseRequest("CENTRAL", UUID.fromString(central), destino), john);
                resultado.add(r.copiados() + " " + r.omitidos().size());
            }
        }
        assertEquals(List.of("621 0", "25 0", "591 16", "0 621", "0 25", "0 607"), resultado);
        assertEquals(
                List.of("0.900000", "0.320000", "0.220000", "0.850000"),
                base.leer("SELECT i.precio_unitario " + delProyecto(proyecto)
                        + "AND lower(i.descripcion) = 'agua' ORDER BY i.id"));
    }

    /** El mismo código y el mismo insumo, con otro precio o ya sin enlace: se queda el del proyecto. */
    @Test
    void copiar_una_base_no_pisa_ni_repite_el_insumo_que_ya_estaba() {
        long proyecto = proyectoVacio();
        long peon = elegir(proyecto, "MO-002");
        long cemento = elegir(proyecto, "MA-003");
        editar(proyecto, peon, "Peón (EO E2)", "h", new BigDecimal("4.99"));
        base.ejecutar("UPDATE insumo SET insumo_central_id = NULL WHERE id = " + cemento);

        var r = bases.copiar(
                new CopiarBaseRequest("CENTRAL", UUID.fromString(TULCAN), publico("proyecto", proyecto)), john);

        assertEquals(
                "619 [MA-003, MO-002]",
                r.copiados() + " " + r.omitidos().stream().sorted().toList());
        assertEquals(List.of("4.990000"), base.leer("SELECT precio_unitario FROM insumo WHERE id = " + peon));
        assertEquals(List.of("621"), base.leer("SELECT count(*) " + delProyecto(proyecto)));
    }

    private List<String> codigos(long proyecto) {
        return base.leer("SELECT i.codigo || i.descripcion " + delProyecto(proyecto) + "ORDER BY 1");
    }

    private long copiar(String codigo) {
        UUID ejemplo = UUID.fromString(
                base.leer("SELECT public_id FROM proyecto WHERE codigo = '" + codigo + "' AND disponible_para_copiar")
                        .getFirst());
        return numero("SELECT id FROM proyecto WHERE public_id = '"
                + copias.copiarEjemplo(ejemplo, john, new CopiarProyectoRequest(null, null))
                        .proyecto()
                        .id() + "'");
    }

    private long proyectoVacio() {
        return numero("INSERT INTO proyecto (usuario_id, nombre_proyecto, anio, direccion_institucional) VALUES ("
                + john + ", 'Obra', 2026, 'UCE') RETURNING id");
    }

    private long elegir(long proyecto, String codigo) {
        UUID central = UUID.fromString(
                base.leer("SELECT public_id " + deTulcan(codigo)).getFirst());
        return elegidos.elegir(central, proyecto, john, UsarPrecio.PROYECTO).insumo().id;
    }

    private void renombrar(long insumo, String codigo) {
        cambiar(insumo, codigo, null);
    }

    private void cambiar(long insumo, String codigo, TipoInsumo tipo) {
        String[] f = base.leer(
                        "SELECT concat_ws('|', base_id, unidad, precio_unitario, descripcion) FROM insumo WHERE id = "
                                + insumo)
                .getFirst()
                .split("\\|", 4);
        insumos.actualizar(
                Long.parseLong(f[0]),
                publico("insumo", insumo),
                new InsumoEditarRequest(codigo, tipo, f[3], f[1], new BigDecimal(f[2])));
    }

    /** @param precio nulo para guardar el que tiene */
    private void editar(long proyecto, long insumo, String descripcion, String unidad, BigDecimal precio) {
        BigDecimal actual = new BigDecimal(base.leer("SELECT precio_unitario FROM insumo WHERE id = " + insumo)
                .getFirst());
        insumos.actualizar(
                numero("SELECT id FROM base_insumos WHERE proyecto_id = " + proyecto),
                publico("insumo", insumo),
                new InsumoEditarRequest(descripcion, unidad, precio == null ? actual : precio));
    }

    private void central(String cambio, String codigo) {
        base.ejecutar("UPDATE insumo SET " + cambio + " WHERE id = (SELECT id " + deTulcan(codigo) + ")");
    }

    private static String deTulcan(String codigo) {
        return "FROM insumo WHERE codigo = '" + codigo
                + "' AND base_id = (SELECT id FROM base_insumos WHERE public_id = '" + TULCAN + "')";
    }

    private static String delProyecto(long proyecto) {
        return "FROM insumo i JOIN base_insumos b ON b.id = i.base_id WHERE b.proyecto_id = " + proyecto + " ";
    }

    private List<String> delProyectoVacio(long proyecto) {
        return base.leer("SELECT concat_ws('|', i.codigo, i.descripcion, i.unidad, "
                + "(i.insumo_central_id IS NOT NULL)::text) " + delProyecto(proyecto) + "ORDER BY i.id");
    }

    private List<String> enlacesYFechas(long proyecto) {
        return base.leer("SELECT concat_ws('|', count(*), count(i.insumo_central_id), "
                + "string_agg(DISTINCT (i.updated_at AT TIME ZONE 'America/Guayaquil')::date::text, '+')) "
                + delProyecto(proyecto));
    }

    private List<String> enlazado(long insumo) {
        return base.leer("SELECT (insumo_central_id IS NOT NULL)::text FROM insumo WHERE id = " + insumo);
    }

    private List<String> fecha(long insumo) {
        return base.leer("SELECT (updated_at AT TIME ZONE 'America/Guayaquil')::date FROM insumo WHERE id = " + insumo);
    }

    private UUID publico(String tabla, long id) {
        return UUID.fromString(base.leer("SELECT public_id FROM " + tabla + " WHERE id = " + id)
                .getFirst());
    }

    private long numero(String sql) {
        return Long.parseLong(base.leer(sql).getFirst());
    }
}
