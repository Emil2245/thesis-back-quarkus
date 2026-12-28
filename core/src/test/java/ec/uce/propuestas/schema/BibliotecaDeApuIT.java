package ec.uce.propuestas.schema;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import ec.uce.propuestas.apu.dto.ApuCrearRequest;
import ec.uce.propuestas.apu.service.ApuCrudService;
import ec.uce.propuestas.insumo.entity.TipoInsumo;
import ec.uce.propuestas.insumo.service.IdentidadInsumo;
import ec.uce.propuestas.plantilla.dto.AdvertenciaPlantillaResponse;
import ec.uce.propuestas.plantilla.dto.OrigenPlantillaResponse;
import ec.uce.propuestas.plantilla.dto.PlantillaApuCrearRequest;
import ec.uce.propuestas.plantilla.entity.PlantillaApu;
import ec.uce.propuestas.plantilla.service.PlantillaApuService;
import ec.uce.propuestas.plantilla.service.PlantillaProyectoService;
import ec.uce.propuestas.presupuesto.dto.PlantillaLoteRequest;
import ec.uce.propuestas.presupuesto.service.PlantillaLoteService;
import ec.uce.propuestas.proyecto.ejemplo.CopiaProyectoService;
import ec.uce.propuestas.proyecto.ejemplo.CopiarProyectoRequest;
import ec.uce.propuestas.support.CuentasDePrueba;
import ec.uce.propuestas.support.ProyectosSembrados;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.stream.Collectors;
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

    @Inject
    DataSource ds;

    @Inject
    ApuCrudService apus;

    @Inject
    PlantillaApuService plantillas;

    @Inject
    PlantillaProyectoService deProyectos;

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
            List<UUID> ids = List.copyOf(plantillas.keySet());
            for (int i = 0; i < ids.size(); i += 20) {
                var lote = lotes.aplicar(
                        presupuesto(copia),
                        new PlantillaLoteRequest(null, ids.subList(i, Math.min(i + 20, ids.size()))),
                        john);
                for (var r : lote.resultados()) {
                    assertEquals(List.of(), r.advertencias(), r.plantillaNombre());
                    String costo = base.leer(
                                    "SELECT trim_scale(costo_directo) FROM apu WHERE public_id = '" + r.apuId() + "'")
                            .getFirst();
                    assertEquals(esperado.get(plantillas.get(r.plantillaId())), costo, r.plantillaNombre());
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
                "«Martillo neumático» (h) ya estaba en el proyecto a 6.125 y se mantiene. "
                        + "En la base de insumos cuesta 4.85",
                aviso.mensaje());
        assertEquals(
                List.of("6.125000"),
                base.leer("SELECT i.precio_unitario " + delProyecto(proyecto) + "AND i.descripcion LIKE 'Martillo%'"));

        base.ejecutar("INSERT INTO capitulo (presupuesto_id, item, descripcion, orden) SELECT id, '1', 'Obra', 1 "
                + "FROM presupuesto WHERE proyecto_id = " + proyecto);
        var lote = lotes.aplicar(
                presupuesto(proyecto),
                new PlantillaLoteRequest(null, List.of(plantilla, plantilla("Picado y retiro de gres"))),
                john);
        assertEquals(List.of(aviso), lote.resultados().getFirst().advertencias());
        assertEquals(List.of(aviso), lote.resultados().get(1).advertencias());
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
        String martillo = "public_id = '0192f6c4-7c8a-7abc-8102-020000000001'";
        base.ejecutar("UPDATE insumo SET descripcion = 'Martillo demoledor', codigo = 'EQ-9999', "
                + "precio_unitario = 5 WHERE " + martillo);
        long corregido = proyectoVacio();
        assertEquals(List.of(), aplicar(corregido, plantilla(PICADO)));
        assertEquals(List.of("EQ-9999|Martillo demoledor|5.000000"), equipos(corregido));
        assertEquals(List.of(), aplicar(corregido, plantilla(PICADO)));
        assertEquals(1, equipos(corregido).size());

        base.ejecutar("DELETE FROM insumo WHERE " + martillo);
        // Ni el proyecto que lo copió con otro texto ni uno vacío: el EQ-0001 que queda es una retroexcavadora.
        for (long proyecto : List.of(corregido, proyectoVacio())) {
            List<String> antes = equipos(proyecto);
            List<AdvertenciaPlantillaResponse> avisos = aplicar(proyecto, plantilla(PICADO));
            assertEquals(
                    List.of("codigo-de-otro-insumo"),
                    avisos.stream().map(AdvertenciaPlantillaResponse::motivo).toList());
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

        UUID deProyecto = deProyectos
                .guardarDesdeProyecto(publicoDe(copia), "Obra", null, john)
                .id();
        var nuevo = deProyectos.aplicar(deProyecto, "Otra obra", john);
        // Solo falta el que no está en la base central, una herramienta menor escrita como equipo.
        assertEquals(
                List.of("EQ-0005"),
                nuevo.advertencias().stream()
                        .map(AdvertenciaPlantillaResponse::insumoCodigo)
                        .toList());
        long otra = numero(
                "SELECT id FROM proyecto WHERE public_id = '" + nuevo.proyecto().id() + "'");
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
        assertEquals(null, deLaLista.descripcionRubro());
        assertTrue(
                plantillas.buscar(john, List.of(PlantillaApu.Tipo.SISTEMA), "picado masillado", 0, 20).items().stream()
                        .anyMatch(
                                p -> p.id().equals(id) && p.origen().proyecto().equals("Cubiertas UPEC")));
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

    private UUID publicoDe(long proyecto) {
        return UUID.fromString(base.leer("SELECT public_id FROM proyecto WHERE id = " + proyecto)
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
