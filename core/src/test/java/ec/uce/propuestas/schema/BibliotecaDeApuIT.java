package ec.uce.propuestas.schema;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTimeout;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import ec.uce.propuestas.apu.dto.ApuCrearRequest;
import ec.uce.propuestas.apu.service.ApuCrudService;
import ec.uce.propuestas.common.dto.Page;
import ec.uce.propuestas.insumo.entity.TipoInsumo;
import ec.uce.propuestas.insumo.service.IdentidadInsumo;
import ec.uce.propuestas.plantilla.admin.PlantillaApuAdminService;
import ec.uce.propuestas.plantilla.admin.dto.PlantillaApuAdminResponse;
import ec.uce.propuestas.plantilla.dto.AdvertenciaPlantillaResponse;
import ec.uce.propuestas.plantilla.dto.OrigenPlantillaResponse;
import ec.uce.propuestas.plantilla.dto.PlantillaApuCrearRequest;
import ec.uce.propuestas.plantilla.dto.PlantillaApuResumenResponse;
import ec.uce.propuestas.plantilla.entity.PlantillaApu;
import ec.uce.propuestas.plantilla.service.PlantillaApuService;
import ec.uce.propuestas.presupuesto.dto.PlantillaLoteRequest;
import ec.uce.propuestas.presupuesto.dto.PlantillaLoteResponse;
import ec.uce.propuestas.presupuesto.service.PlantillaLoteService;
import ec.uce.propuestas.proyecto.ejemplo.CopiaProyectoService;
import ec.uce.propuestas.proyecto.ejemplo.CopiarProyectoRequest;
import ec.uce.propuestas.support.CuentasDePrueba;
import ec.uce.propuestas.support.ProyectosSembrados;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import java.math.BigDecimal;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Las plantillas del sistema, sacadas de los tres documentos publicados (plan 062). */
@QuarkusTest
class BibliotecaDeApuIT {

    private static final Map<String, String> DOCUMENTOS = Map.of(
            ProyectosSembrados.TULCAN, "COTO-CSB-TU-2025-001",
            ProyectosSembrados.LICO, "LICO-UPEC-2026-004",
            ProyectosSembrados.RECEP, "RE-CEP-UPEC-2025-014");

    /** Cada línea con insumo {@code l} de cada plantilla {@code p}, con el insumo central {@code c} que nombra. */
    private static final String LINEAS = "FROM plantilla_apu p, "
            + "jsonb_path_query(p.snapshot_secciones, '$.secciones[*]') s, jsonb_array_elements(s->'lineas') l "
            + "LEFT JOIN insumo c ON c.public_id = (l->>'insumoCentralId')::uuid "
            + "LEFT JOIN base_insumos b ON b.id = c.base_id WHERE l->'esHerramientaMenor' IS DISTINCT FROM 'true' ";

    /** Un APU de cubiertas que usa {@code EQ-0001}, el martillo neumático. */
    private static final String PICADO = "Picado y retiro de masillado existente";

    private static final String MARTILLO = "public_id = '0192f6c4-7c8a-7abc-8102-020000000001'";

    private static final String NO_DISPONIBLE = "«Martillo neumático» (h) no está disponible en la base de insumos. "
            + "Elige otro insumo en la fila o completa su precio";

    @Inject
    DataSource ds;

    @Inject
    ApuCrudService apus;

    @Inject
    PlantillaApuService plantillas;

    @Inject
    PlantillaApuAdminService deAdministracion;

    @Inject
    PlantillaLoteService lotes;

    @Inject
    CopiaProyectoService copias;

    ProyectosSembrados base;
    long john;

    @BeforeEach
    void cargar() {
        base = ProyectosSembrados.vacia(ds);
        CuentasDePrueba.crear(ds);
        base.cargarCatalogo();
        john = numero("SELECT id FROM usuario WHERE email = '" + CuentasDePrueba.JOHN + "'");
    }

    @Test
    void son_694_sin_repetidas_y_cada_linea_nombra_el_insumo_de_su_base() throws Exception {
        assertEquals(
                List.of(
                        "Centro Médico Tulcán|COTO-CSB-TU-2025-001|292",
                        "Cubiertas UPEC|LICO-UPEC-2026-004|11",
                        "Estancia académica UPEC|RE-CEP-UPEC-2025-014|391"),
                base.leer(
                        "SELECT concat_ws('|', o->>'proyecto', o->>'proceso', count(*)) "
                                + "FROM plantilla_apu, jsonb_path_query(snapshot_secciones, '$.origen') o "
                                + "WHERE tipo = 'SISTEMA' AND descripcion_rubro IS NULL GROUP BY o->>'proyecto', o->>'proceso' ORDER BY 1"));
        assertEquals(
                List.of(),
                base.leer("SELECT p.nombre || l " + LINEAS + "AND (c.id IS NULL OR "
                        + "(c.tipo, c.codigo, c.descripcion, c.unidad) IS DISTINCT FROM (s->>'tipo', "
                        + "l->>'insumoCodigo', l->>'insumoDescripcion', l->>'insumoUnidad') "
                        + "OR strpos(b.nombre, p.snapshot_secciones#>>'{origen,proceso}') = 0)"));
        assertEquals(
                List.of(),
                base.leer("SELECT p.nombre || l FROM plantilla_apu p, "
                        + "jsonb_path_query(p.snapshot_secciones, '$.secciones[*].lineas[*]') l, jsonb_each(l) c "
                        + "WHERE c.key ~* 'precio|costo|tarifa'"));

        Map<List<Object>, String> vistas = new HashMap<>();
        List<String> repetidas = new ArrayList<>();
        ObjectMapper json = new ObjectMapper();
        for (String fila : base.leer("SELECT json_build_object('nombre', nombre, 'unidad', unidad, 'contenido', "
                + "snapshot_secciones) FROM plantilla_apu ORDER BY id")) {
            JsonNode p = json.readTree(fila);
            String antes = vistas.putIfAbsent(composicion(p), p.toString());
            if (antes != null) repetidas.add(antes + "\n" + p);
        }
        assertEquals(List.of(), repetidas);
    }

    /** Nombre, unidad, insumos con su cantidad y rendimiento y herramienta menor; nada más distingue a dos APU. */
    private static List<Object> composicion(JsonNode p) {
        List<String> lineas = new ArrayList<>();
        for (JsonNode s : p.at("/contenido/secciones")) {
            for (JsonNode l : s.get("lineas")) {
                boolean hm = l.path("esHerramientaMenor").asBoolean();
                lineas.add(
                        hm
                                ? "HM " + l.path("porcentajeHerramientaMenor").asText()
                                : new IdentidadInsumo(
                                                TipoInsumo.valueOf(s.get("tipo").asText()),
                                                l.get("insumoDescripcion").asText(),
                                                l.get("insumoUnidad").asText())
                                        + sinCeros(l.path("cantidad"))
                                        + sinCeros(l.path("rendimiento")));
            }
        }
        var nombre = new IdentidadInsumo(
                TipoInsumo.MATERIAL, p.get("nombre").asText(), p.get("unidad").asText());
        return List.of(nombre, lineas.stream().sorted().toList());
    }

    private static String sinCeros(JsonNode numero) {
        return numero.isMissingNode()
                ? "|"
                : "|" + new BigDecimal(numero.asText()).stripTrailingZeros().toPlainString();
    }

    /** En un proyecto vacío, con la regla de redondeo de su documento y sin nada que avisar. */
    @Test
    void cada_plantilla_da_el_costo_directo_del_documento_y_en_su_ejemplo_no_repite_insumos() {
        base.cargarEjemplos(ProyectosSembrados.ADMIN);
        for (var documento : DOCUMENTOS.entrySet()) {
            Map<String, String> esperado = costosPublicados(documento.getKey());
            Map<UUID, String> plantillas = plantillasDe(documento.getValue());
            long vacio = proyectoConReglaDe(documento.getKey());
            Map<String, String> distintas = new TreeMap<>();
            for (var plantilla : plantillas.entrySet()) {
                String apu = plantilla.getValue();
                String da = aplicarSinGuardar(vacio, plantilla.getKey());
                if (!da.equals(esperado.get(apu))) distintas.put(apu, da + " en vez de " + esperado.get(apu));
            }
            assertEquals(Map.of(), distintas, documento.getKey());

            long copia = numero("SELECT id FROM proyecto WHERE public_id = '"
                    + copias.copiarEjemplo(ejemplo(documento.getKey()), john, new CopiarProyectoRequest(null, null))
                            .proyecto()
                            .id()
                    + "'");
            String insumos = base.leer("SELECT count(*) " + delProyecto(copia)).getFirst();
            conCapitulo(vacio);
            List<UUID> ids = List.copyOf(plantillas.keySet());
            // También todas juntas en el vacío: el documento repite nombres con otro precio, y vale el de cada una.
            for (long proyecto : List.of(vacio, copia)) {
                for (int i = 0; i < ids.size(); i += 20) {
                    for (var r : enLote(proyecto, ids.subList(i, Math.min(i + 20, ids.size())))) {
                        assertEquals(List.of(), r.advertencias(), r.plantillaNombre());
                        String costo = base.leer("SELECT trim_scale(costo_directo) FROM apu WHERE public_id = '"
                                        + r.apuId() + "'")
                                .getFirst();
                        assertEquals(esperado.get(plantillas.get(r.plantillaId())), costo, r.plantillaNombre());
                    }
                }
            }
            assertEquals(
                    insumos, base.leer("SELECT count(*) " + delProyecto(copia)).getFirst(), documento.getKey());
        }
    }

    /** Se mantiene el precio del proyecto y se avisa una vez, aunque el insumo esté en varias plantillas. */
    @Test
    void si_el_proyecto_tiene_el_insumo_a_otro_precio_se_mantiene_y_se_avisa() {
        long proyecto = proyectoVacio();
        UUID plantilla = plantilla(PICADO);
        assertEquals(List.of(), aplicar(proyecto, plantilla));
        base.ejecutar("UPDATE insumo SET codigo = 'MARTILLO', precio_unitario = 6.125 WHERE id = (SELECT i.id "
                + delProyecto(proyecto) + "AND i.codigo = 'EQ-0001')");

        List<AdvertenciaPlantillaResponse> avisos = aplicar(proyecto, plantilla);

        assertEquals(1, avisos.size(), "" + avisos);
        AdvertenciaPlantillaResponse aviso = avisos.getFirst();
        assertEquals("insumo-con-otro-precio", aviso.motivo());
        assertEquals("EQ-0001", aviso.insumoCodigo());
        assertEquals("MARTILLO", aviso.codigoProyecto());
        assertEquals("Martillo neumático", aviso.insumoDescripcion());
        assertEquals("h", aviso.insumoUnidad());
        assertEquals(0, new BigDecimal("6.125").compareTo(aviso.precioProyecto()));
        assertEquals(0, new BigDecimal("4.85").compareTo(aviso.precioReferencia()));
        assertEquals(
                "En tu proyecto, «Martillo neumático» (h) cuesta 6.125 y se usa ese precio. "
                        + "En la base de insumos cuesta 4.85",
                aviso.mensaje());
        assertEquals(
                List.of("6.125000"),
                base.leer("SELECT i.precio_unitario " + delProyecto(proyecto) + "AND i.descripcion LIKE 'Martillo%'"));

        conCapitulo(proyecto);
        for (var r : enLote(proyecto, List.of(plantilla, plantilla("Picado y retiro de gres")))) {
            assertEquals(List.of(aviso), r.advertencias());
        }

        // Una plantilla antigua solo trae el código: no se sabe si el de la base es el mismo, y no se compara.
        base.ejecutar("INSERT INTO plantilla_apu (nombre, tipo, unidad, snapshot_secciones) VALUES ('Antigua', "
                + "'SISTEMA', 'u', '{\"secciones\": [{\"tipo\": \"EQUIPO\", \"lineas\": "
                + "[{\"insumoCodigo\": \"EQ-0001\", \"cantidad\": \"1\", \"rendimiento\": \"1\"}]}]}')");
        long conMartillo = proyectoVacio();
        aplicar(conMartillo, plantilla);
        base.ejecutar("UPDATE insumo SET precio_unitario = 6.125 WHERE id = (SELECT i.id " + delProyecto(conMartillo)
                + "AND i.codigo = 'EQ-0001')");
        assertEquals(List.of(), aplicar(conMartillo, plantilla("Antigua")));
        assertEquals(List.of("EQ-0001|Martillo neumático|6.125000"), equipos(conMartillo));
    }

    /** El cemento lo trae la primera del lote: el aviso de la segunda no puede decir que ya estaba. */
    @Test
    void en_un_lote_sobre_un_proyecto_vacio_el_aviso_de_precio_tambien_es_cierto() {
        long proyecto = proyectoVacio();
        conCapitulo(proyecto);
        String conCemento = "SELECT p.public_id " + LINEAS + "AND l->>'insumoDescripcion' ILIKE 'cemento portland' "
                + "AND p.snapshot_secciones#>>'{origen,proceso}' = '%s' ORDER BY p.id LIMIT 1";
        List<UUID> dos = Stream.of("COTO-CSB-TU-2025-001", "RE-CEP-UPEC-2025-014")
                .map(d -> UUID.fromString(base.leer(conCemento.formatted(d)).getFirst()))
                .toList();

        var resultados = enLote(proyecto, dos);

        assertEquals(List.of(), resultados.getFirst().advertencias());
        assertEquals(
                List.of("En tu proyecto, «Cemento portland» (kg) cuesta 0.16 y se usa ese precio. "
                        + "En la base de insumos cuesta 0.18"),
                resultados.get(1).advertencias().stream()
                        .map(AdvertenciaPlantillaResponse::mensaje)
                        .filter(m -> m.contains("«Cemento"))
                        .toList());
    }

    /** {@code EQ-0001} es el martillo de cubiertas y la retroexcavadora de la estancia. */
    @Test
    void cada_plantilla_encuentra_el_insumo_de_su_base_aunque_otra_tenga_el_mismo_codigo() {
        long proyecto = proyectoVacio();
        aplicar(proyecto, plantilla(PICADO));
        String estancia = "SELECT p.public_id " + LINEAS + "AND l->>'insumoCodigo' = 'EQ-0001' "
                + "AND p.snapshot_secciones#>>'{origen,proceso}' = 'RE-CEP-UPEC-2025-014' ORDER BY p.id LIMIT 1";
        aplicar(proyecto, UUID.fromString(base.leer(estancia).getFirst()));

        assertEquals(
                List.of("EQ-0001|Martillo neumático|LICO", "EQ-0001 (2)|Retroexcavadora|RE-CEP"),
                base.leer("SELECT concat_ws('|', i.codigo, i.descripcion, (SELECT CASE WHEN b2.nombre LIKE '%LICO%' "
                        + "THEN 'LICO' ELSE 'RE-CEP' END FROM insumo c JOIN base_insumos b2 ON b2.id = c.base_id "
                        + "WHERE c.id = i.insumo_central_id)) " + delProyecto(proyecto)
                        + "AND i.codigo LIKE 'EQ-0001%' ORDER BY i.id"));
    }

    @Test
    void si_el_administrador_corrige_o_borra_el_insumo_central_la_plantilla_sigue_sirviendo() {
        base.ejecutar("UPDATE insumo SET descripcion = 'Martillo demoledor', codigo = 'EQ-9999', "
                + "precio_unitario = 5 WHERE " + MARTILLO);
        long corregido = proyectoVacio();
        assertEquals(List.of(), aplicar(corregido, plantilla(PICADO)));
        assertEquals(List.of("EQ-9999|Martillo demoledor|5.000000"), equipos(corregido));
        assertEquals(List.of(), aplicar(corregido, plantilla(PICADO)));
        assertEquals(1, equipos(corregido).size());

        base.ejecutar("DELETE FROM insumo WHERE " + MARTILLO);
        // Ni el proyecto que lo copió con otro texto ni uno vacío: el EQ-0001 que queda es una retroexcavadora.
        for (long proyecto : List.of(corregido, proyectoVacio())) {
            List<String> antes = equipos(proyecto);
            List<AdvertenciaPlantillaResponse> avisos = aplicar(proyecto, plantilla(PICADO));
            assertEquals(
                    List.of(NO_DISPONIBLE),
                    avisos.stream().map(AdvertenciaPlantillaResponse::mensaje).toList());
            assertEquals("no-existe-en-base-proyecto", avisos.getFirst().motivo());
            assertEquals("EQ-0001", avisos.getFirst().insumoCodigo());
            assertEquals(antes, equipos(proyecto));
            assertEquals(
                    List.of("Martillo neumático|h|0.000000"),
                    base.leer("SELECT concat_ws('|', d.descripcion, d.unidad, d.costo) FROM apu_detalle d "
                            + "JOIN apu_seccion s ON s.id = d.seccion_id JOIN apu a ON a.id = s.apu_id "
                            + "JOIN presupuesto p ON p.id = a.presupuesto_id WHERE p.proyecto_id = " + proyecto
                            + " AND d.insumo_id IS NULL AND NOT d.es_herramienta_menor"));
        }
    }

    /** El proyecto tiene uno hecho a mano, con el texto nuevo y sin enlace. */
    @Test
    void el_texto_corregido_del_central_reconoce_el_insumo_del_proyecto() {
        base.ejecutar("UPDATE insumo SET descripcion = 'Martillo demoledor' WHERE " + MARTILLO);
        long proyecto = proyectoVacio();
        base.ejecutar("WITH b AS (INSERT INTO base_insumos (nombre, tipo, proyecto_id) VALUES ('Obra', 'PROYECTO', "
                + proyecto + ") RETURNING id) INSERT INTO insumo (base_id, codigo, tipo, descripcion, unidad, "
                + "precio_unitario) SELECT id, 'MD', 'EQUIPO', 'Martillo demoledor', 'h', 4.85 FROM b");

        assertEquals(List.of(), aplicar(proyecto, plantilla(PICADO)));
        assertEquals(List.of("MD|Martillo demoledor|4.850000"), equipos(proyecto));
    }

    /** El enlace basta para reconocerlo, aunque el central tenga ya otro texto. */
    @Test
    void el_que_viene_del_central_gana_a_uno_igual_hecho_a_mano_con_el_codigo_de_la_plantilla() {
        long proyecto = proyectoVacio();
        aplicar(proyecto, plantilla(PICADO));
        String suBase = "base_id = (SELECT id FROM base_insumos WHERE proyecto_id = " + proyecto + ")";
        base.ejecutar("UPDATE insumo SET codigo = 'MARTILLO', precio_unitario = 6.125 WHERE codigo = 'EQ-0001' AND "
                + suBase);
        base.ejecutar(
                "INSERT INTO insumo (base_id, codigo, tipo, descripcion, unidad, precio_unitario) SELECT base_id, "
                        + "'EQ-0001', tipo, descripcion, unidad, 9 FROM insumo WHERE codigo = 'MARTILLO' AND "
                        + suBase);
        base.ejecutar("UPDATE insumo SET descripcion = 'Martillo demoledor' WHERE " + MARTILLO);

        assertEquals(
                List.of("MARTILLO"),
                aplicar(proyecto, plantilla(PICADO)).stream()
                        .map(AdvertenciaPlantillaResponse::codigoProyecto)
                        .toList());
    }

    /** Un precio por caja no sirve para una cantidad en unidades, y el de una base archivada ya no se ofrece. */
    @Test
    void si_el_central_cambio_de_unidad_o_su_base_esta_archivada_la_fila_queda_pendiente() {
        base.ejecutar("UPDATE insumo SET unidad = 'caja' WHERE public_id = '0192f6c4-7c8a-7abc-8102-020000000022'");
        assertEquals(
                List.of("MAT-0009|no-existe-en-base-proyecto|«Rejilla de aluminio tipo cúpula 110mm» (u) no está "
                        + "disponible en la base de insumos. Elige otro insumo en la fila o completa su precio"),
                aplicar(proyectoVacio(), plantilla("Rejilla tipo cúpula 110 mm")).stream()
                        .map(a -> a.insumoCodigo() + "|" + a.motivo() + "|" + a.mensaje())
                        .toList());

        // La base archivada también: el EQ-0001 que queda es una retroexcavadora que el usuario no tiene.
        base.ejecutar("UPDATE base_insumos SET archivada = true WHERE nombre LIKE '%LICO%'");
        long proyecto = proyectoVacio();
        assertTrue(aplicar(proyecto, plantilla(PICADO)).stream()
                .anyMatch(a -> a.mensaje().equals(NO_DISPONIBLE)));
        assertEquals(List.of(), equipos(proyecto));
    }

    /** Por el comienzo de cada palabra; las que ya se encontraban van primero (plan 062). */
    @Test
    void se_busca_por_el_comienzo_de_la_palabra() {
        // La raíz los reconoce a todos menos a los tres últimos, que se comparan tal como están escritos.
        Map<String, Long> esperado = Map.ofEntries(
                Map.entry("excav", 20L),
                Map.entry("excavaciones", 20L),
                Map.entry("110", 14L),
                Map.entry("tubería pvc 110", 4L),
                Map.entry("pvc 3/4\"", 3L),
                Map.entry("\"hormigón simple\"", 9L),
                Map.entry("hormigón -losa", 35L),
                Map.entry("-losa -tubo", 680L),
                Map.entry("eléctri", 17L),
                Map.entry("desagü", 6L),
                Map.entry("contra", 15L));
        assertEquals(
                esperado,
                esperado.keySet().stream()
                        .collect(Collectors.toMap(q -> q, q -> buscar(q).total())));

        List<String> tubos = buscar("tubo").items().stream()
                .limit(7)
                .map(PlantillaApuResumenResponse::nombre)
                .toList();
        assertTrue(tubos.stream().allMatch(n -> n.toLowerCase().matches(".*\\btubos?\\b.*")), "" + tubos);
        for (String q : List.of(
                "&|!():*'\"-", "'", "''", "tubo'", "a\\b", "!tubo", "\"", "-", "tubo &", "x".repeat(3000), "🚧", " ")) {
            assertTrue(buscar(q).total() >= 0, q);
        }
    }

    /** «contra» solo aparece al comparar el texto tal como está escrito: la lista sale de esa misma comparación. */
    @Test
    void la_segunda_busqueda_tambien_se_ve_por_paginas() {
        List<String> nombres = new ArrayList<>();
        for (int pagina = 0; pagina < 3; pagina++) {
            var r = plantillas.buscar(john, List.of(PlantillaApu.Tipo.SISTEMA), "contra", pagina, 10);
            assertEquals(15, r.total());
            assertEquals(List.of(10, 5, 0).get(pagina), r.items().size());
            r.items().forEach(p -> nombres.add(p.id() + " " + p.nombre()));
        }
        assertEquals(15, Set.copyOf(nombres).size());
        assertTrue(nombres.stream().allMatch(n -> n.toLowerCase().contains(" contra")), "" + nombres);

        // «-losas» quita también las que dicen «losa»; comparando el texto no lo haría.
        assertEquals(17, buscar("eléctri").total());
        assertEquals(0, buscar("eléctri -losas").total());
    }

    /** El documento tiene nombres más largos que los de la biblioteca, que se cortan en 255. */
    @Test
    void pegar_un_nombre_mas_largo_que_el_de_la_biblioteca_lo_encuentra() {
        String nombre = base.leer("SELECT nombre FROM plantilla_apu ORDER BY length(nombre) DESC, id LIMIT 1")
                .getFirst();
        assertEquals(255, nombre.length());
        assertEquals(
                nombre,
                buscar(nombre + " de operación y paro".repeat(14))
                        .items()
                        .getFirst()
                        .nombre());
    }

    /** Un guion entre espacios separa; pegado a la palabra, la excluye. */
    @Test
    void al_pegar_el_nombre_de_una_plantilla_sale_esa_plantilla() {
        List<String> nombres = base.leer("SELECT DISTINCT nombre FROM plantilla_apu WHERE tipo = 'SISTEMA'");
        assertTrue(nombres.stream().filter(n -> n.contains(" - ")).count() >= 20);
        assertEquals(
                List.of(),
                nombres.stream()
                        .filter(n -> buscar(n).items().stream()
                                .noneMatch(p -> p.nombre().equals(n)))
                        .toList());

        assertEquals(buscar("hormigón losa").total(), buscar("hormigón - losa").total());
        assertEquals(35, buscar("hormigón -losa").total());
        assertEquals(35, buscar("hormigón - -losa -").total());
        assertEquals(17, buscar("eléctri -").total());
        // Un nombre con un guion pegado se encuentra entero; en cualquier otra búsqueda, ese guion excluye.
        assertTrue(nombres.stream().anyMatch(n -> n.startsWith("Sum. inst. bomba 1 -motor ")));
        assertEquals(0, buscar("bomba 1 -motor hidroneumático").total());
    }

    /** Con la búsqueda entera, las dos primeras tardaban más de 20 s. */
    @Test
    void una_busqueda_enorme_no_ocupa_la_base() {
        assertTimeout(Duration.ofSeconds(5), () -> {
            for (String q : List.of("de ", "a or b or ", "-z ", "\"d e\" or ")) buscar(q.repeat(1300));
        });
    }

    private Page<PlantillaApuResumenResponse> buscar(String q) {
        return plantillas.buscar(john, List.of(PlantillaApu.Tipo.SISTEMA), q, 0, 20);
    }

    /** El texto del ejemplo no se corrige y el de la base central sí: los une el identificador. */
    @Test
    void lo_que_se_guarda_de_un_ejemplo_encuentra_los_insumos_corregidos() {
        base.cargarEjemplo(ProyectosSembrados.LICO, ProyectosSembrados.ADMIN);
        long copia = numero("SELECT id FROM proyecto WHERE public_id = '"
                + copias.copiarEjemplo(ejemplo(ProyectosSembrados.LICO), john, new CopiarProyectoRequest(null, null))
                        .proyecto()
                        .id()
                + "'");
        long apu = numero("SELECT a.id FROM apu a JOIN presupuesto p ON p.id = a.presupuesto_id WHERE p.es_vigente "
                + "AND a.codigo = '1' AND p.proyecto_id = " + copia);
        UUID personal = plantillas
                .guardarDesdeApu(apu, new PlantillaApuCrearRequest("Mía", null), john)
                .id();

        long proyecto = proyectoVacio();
        assertEquals(List.of(), aplicar(proyecto, personal));
        assertEquals(List.of("EQ-0001|Martillo neumático|4.850000"), equipos(proyecto));

        // Los 11 APU en un lote: cada insumo sale de su base central con el texto corregido.
        List<UUID> todas = base
                .leer("SELECT a.id FROM apu a JOIN presupuesto p ON p.id = a.presupuesto_id WHERE p.es_vigente "
                        + "AND p.proyecto_id = " + copia + " ORDER BY a.id")
                .stream()
                .map(id -> plantillas
                        .guardarDesdeApu(Long.parseLong(id), new PlantillaApuCrearRequest("APU " + id, null), john)
                        .id())
                .toList();
        long otra = proyectoVacio();
        conCapitulo(otra);
        // Solo falta el que no está en la base central, una herramienta menor escrita como equipo.
        assertEquals(
                List.of("EQ-0005"),
                enLote(otra, todas).stream()
                        .flatMap(r -> r.advertencias().stream())
                        .map(AdvertenciaPlantillaResponse::insumoCodigo)
                        .toList());
        assertEquals(
                List.of("25|25"),
                base.leer("SELECT concat_ws('|', count(*), count(i.insumo_central_id)) " + delProyecto(otra)));
        assertTrue(equipos(otra).contains("EQ-0001|Martillo neumático|4.850000"));
    }

    @Test
    void el_origen_se_ve_en_la_lista_y_en_el_detalle() {
        UUID id = plantilla(PICADO);
        var deLaLista = plantillas.listar(john, PICADO).getFirst();
        assertEquals(new OrigenPlantillaResponse("Cubiertas UPEC", "LICO-UPEC-2026-004", "1"), deLaLista.origen());
        assertEquals(deLaLista.origen(), plantillas.detalle(id, john).origen());
        assertEquals(
                deLaLista.origen(),
                PlantillaApuAdminResponse.from(
                                deAdministracion.listar(PICADO, 0, 1).getFirst())
                        .origen());
        assertEquals(null, deLaLista.descripcionRubro());
        assertTrue(
                plantillas.buscar(john, List.of(PlantillaApu.Tipo.SISTEMA), "picado masillado", 0, 20).items().stream()
                        .anyMatch(
                                p -> p.id().equals(id) && p.origen().proyecto().equals("Cubiertas UPEC")));
    }

    private void conCapitulo(long proyecto) {
        base.ejecutar("INSERT INTO capitulo (presupuesto_id, item, descripcion, orden) SELECT id, '1', 'Obra', 1 "
                + "FROM presupuesto WHERE proyecto_id = " + proyecto);
    }

    private List<PlantillaLoteResponse.Resultado> enLote(long proyecto, List<UUID> plantillas) {
        return lotes.aplicar(presupuesto(proyecto), new PlantillaLoteRequest(null, plantillas), john)
                .resultados();
    }

    private List<String> equipos(long proyecto) {
        return base.leer("SELECT concat_ws('|', i.codigo, i.descripcion, i.precio_unitario) " + delProyecto(proyecto)
                + "AND i.tipo = 'EQUIPO' ORDER BY i.id");
    }

    /** El costo directo, o lo que se avisa. No deja rastro: la siguiente encuentra el proyecto vacío. */
    private String aplicarSinGuardar(long proyecto, UUID plantilla) {
        QuarkusTransaction.begin();
        try {
            var creado = crear(proyecto, plantilla);
            return creado.advertencias().isEmpty()
                    ? creado.apu().costoDirecto().stripTrailingZeros().toPlainString()
                    : "" + creado.advertencias();
        } finally {
            QuarkusTransaction.rollback();
        }
    }

    private List<AdvertenciaPlantillaResponse> aplicar(long proyecto, UUID plantilla) {
        return crear(proyecto, plantilla).advertencias();
    }

    private ApuCrudService.ResultadoCrear crear(long proyecto, UUID plantilla) {
        long presupuesto = numero("SELECT id FROM presupuesto WHERE proyecto_id = " + proyecto);
        return apus.crear(presupuesto, new ApuCrearRequest(null, "De la biblioteca", "u", plantilla), john);
    }

    private long proyectoVacio() {
        long proyecto = numero("INSERT INTO proyecto (usuario_id, nombre_proyecto, anio, direccion_institucional) "
                + "VALUES (" + john + ", 'Obra', 2026, 'UCE') RETURNING id");
        base.ejecutar("INSERT INTO presupuesto (proyecto_id, version, es_vigente) VALUES (" + proyecto + ", 1, true)");
        return proyecto;
    }

    private long proyectoConReglaDe(String codigo) {
        long proyecto = proyectoVacio();
        String columnas = base.columnas("parametros_proyecto").stream()
                .filter(c -> !c.equals("proyecto_id"))
                .collect(Collectors.joining(", "));
        base.ejecutar("DELETE FROM parametros_proyecto WHERE proyecto_id = " + proyecto);
        base.ejecutar("INSERT INTO parametros_proyecto (proyecto_id, " + columnas + ") SELECT " + proyecto + ", "
                + columnas + " FROM parametros_proyecto WHERE proyecto_id = (SELECT id FROM proyecto WHERE codigo = '"
                + codigo + "' AND disponible_para_copiar)");
        return proyecto;
    }

    private Map<String, String> costosPublicados(String codigo) {
        return pares(base.leer("SELECT a.codigo || '|' || trim_scale(a.costo_directo) FROM apu a JOIN presupuesto p "
                + "ON p.id = a.presupuesto_id JOIN proyecto y ON y.id = p.proyecto_id WHERE p.es_vigente "
                + "AND y.disponible_para_copiar AND y.codigo = '" + codigo + "'"));
    }

    private Map<UUID, String> plantillasDe(String proceso) {
        return pares(base.leer("SELECT public_id || '|' || (snapshot_secciones#>>'{origen,apu}') FROM plantilla_apu "
                        + "WHERE snapshot_secciones#>>'{origen,proceso}' = '" + proceso + "'"))
                .entrySet()
                .stream()
                .collect(Collectors.toMap(e -> UUID.fromString(e.getKey()), Map.Entry::getValue));
    }

    private static Map<String, String> pares(List<String> filas) {
        return filas.stream().map(f -> f.split("\\|")).collect(Collectors.toMap(f -> f[0], f -> f[1]));
    }

    private UUID plantilla(String nombre) {
        return UUID.fromString(base.leer("SELECT public_id FROM plantilla_apu WHERE nombre = '" + nombre + "'")
                .getFirst());
    }

    private UUID ejemplo(String codigo) {
        return UUID.fromString(
                base.leer("SELECT public_id FROM proyecto WHERE codigo = '" + codigo + "' AND disponible_para_copiar")
                        .getFirst());
    }

    private UUID presupuesto(long proyecto) {
        return UUID.fromString(
                base.leer("SELECT public_id FROM presupuesto WHERE es_vigente AND proyecto_id = " + proyecto)
                        .getFirst());
    }

    private static String delProyecto(long proyecto) {
        return "FROM insumo i JOIN base_insumos b ON b.id = i.base_id WHERE b.proyecto_id = " + proyecto + " ";
    }

    private long numero(String sql) {
        return Long.parseLong(base.leer(sql).getFirst());
    }
}
