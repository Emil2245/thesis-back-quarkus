package ec.uce.propuestas.presupuesto.service;

import static org.junit.jupiter.api.Assertions.assertEquals;

import ec.uce.propuestas.cronograma.export.CronogramaCaptureService;
import ec.uce.propuestas.cronograma.export.FormatoExportacion;
import ec.uce.propuestas.support.ObraApi;
import ec.uce.propuestas.usuario.UsuarioRepository;
import ec.uce.propuestas.usuario.auth.RecordingEnviadorCorreo;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

/**
 * Plan 049 — en un capítulo con subcapítulos y rubros directos, los rubros se numeran después de los
 * subcapítulos. Antes el primer subcapítulo y el primer rubro recibían el mismo ítem («1.1»).
 */
@QuarkusTest
class NumeracionRubrosIT {

    @Inject
    RecordingEnviadorCorreo mailbox;

    @Inject
    UsuarioRepository usuarios;

    @Inject
    CronogramaCaptureService capturaCronograma;

    @Inject
    EntityManager em;

    @Test
    void los_rubros_directos_siguen_a_los_subcapitulos() {
        Mixto m = mixto("p49-alta@ex.com");

        assertEquals(Map.of("Obra", "1", "Sub A", "1.1", "Sub B", "1.2", "Otro", "2"), capitulos(m.presupuesto()));
        assertEquals(
                Map.of("D1", "1.3", "D2", "1.4", "A1", "1.1.1", "O1", "2.1", "O2", "2.2"), rubros(m.presupuesto()));
        sinRepetidos(m.presupuesto());
    }

    @Test
    void crear_mover_y_borrar_un_subcapitulo_renumera_los_rubros_del_padre_y_conserva_su_orden() {
        ObraApi obra = ObraApi.nueva(mailbox, "p49-arbol@ex.com");
        String padre = obra.capitulo("Obra");
        String otro = obra.capitulo("Otro");
        List<String> codigos =
                IntStream.rangeClosed(1, 12).mapToObj(i -> "D" + i).toList();
        codigos.forEach(c -> rubro(obra, padre, c));
        rubro(obra, otro, "O1");
        // Sin subcapítulos la numeración empieza en 1, como siempre.
        assertEquals(desde("1.", 1, codigos, "O1", "2.1"), rubros(obra.presupuestoId));

        String a = subcapitulo(obra, padre, "Sub A");
        assertEquals(desde("1.", 2, codigos, "O1", "2.1"), rubros(obra.presupuestoId));
        String b = subcapitulo(obra, padre, "Sub B");
        assertEquals(desde("1.", 3, codigos, "O1", "2.1"), rubros(obra.presupuestoId));

        mover(obra, b, otro, 1);
        assertEquals(desde("1.", 2, codigos, "O1", "2.2"), rubros(obra.presupuestoId));
        sinRepetidos(obra.presupuestoId);

        // El propio capítulo mixto cambia de sitio.
        mover(obra, otro, null, 1);
        assertEquals(desde("2.", 2, codigos, "O1", "1.2"), rubros(obra.presupuestoId));
        sinRepetidos(obra.presupuestoId);

        borrar(obra, "/capitulos/" + a);
        assertEquals(desde("2.", 1, codigos, "O1", "1.2"), rubros(obra.presupuestoId));
        sinRepetidos(obra.presupuestoId);
    }

    @Test
    void borrar_un_rubro_directo_compacta_despues_de_los_subcapitulos() {
        Mixto m = mixto("p49-baja@ex.com");
        String d1 = m.obra.arbol(m.presupuesto()).getString("capitulos[0].rubros.find { it.codigo == 'D1' }.id");

        borrar(m.obra, "/capitulos/" + m.padre + "/rubros/" + d1);

        assertEquals(Map.of("D2", "1.3", "A1", "1.1.1", "O1", "2.1", "O2", "2.2"), rubros(m.presupuesto()));
    }

    @Test
    void el_apu_manual_y_el_lote_de_plantillas_usan_la_misma_numeracion() {
        Mixto m = mixto("p49-otras-altas@ex.com");
        String material = m.obra.insumo("MA-9", "MATERIAL", "3.00");
        m.obra.req()
                .body(Map.of(
                        "codigo", "MAN",
                        "descripcion", "APU manual",
                        "unidad", "u",
                        "capituloId", m.padre,
                        "detalles", List.of(Map.of("seccionTipo", "MATERIAL", "insumoId", material, "cantidad", "1"))))
                .post("/api/v1/presupuestos/" + m.presupuesto() + "/apus/completo")
                .then()
                .statusCode(201);
        assertEquals("1.5", rubros(m.presupuesto()).get("MAN"));

        String plantilla = m.obra.req()
                .body(Map.of("nombre", "Plantilla de un APU"))
                .post("/api/v1/apus/" + m.apuD1 + "/guardar-plantilla")
                .then()
                .statusCode(201)
                .extract()
                .path("id");
        String capitulo = m.obra.req()
                .body(Map.of("capituloId", m.padre, "plantillaIds", List.of(plantilla)))
                .post("/api/v1/presupuestos/" + m.presupuesto() + "/rubros/desde-plantillas")
                .then()
                .statusCode(201)
                .extract()
                .path("presupuesto.capitulos[0].rubros[-1].item");
        assertEquals("1.6", capitulo);
        sinRepetidos(m.presupuesto());
    }

    /** La copia de una versión corrige la numeración antigua; la del proyecto la conserva y la corrige su primer cambio. */
    @Test
    void la_numeracion_antigua_se_corrige_al_copiar_la_version_o_al_cambiar_la_copia_del_proyecto() {
        Mixto m = mixto("p49-copias@ex.com");
        numerarComoAntes(m.presupuesto());
        Map<String, String> antigua = rubros(m.presupuesto());
        assertEquals("1.1", antigua.get("D1"));
        Map<String, String> corregida = new HashMap<>(antigua);
        corregida.put("D1", "1.3");
        corregida.put("D2", "1.4");

        String copia = m.obra.duplicarVersion();
        assertEquals(corregida, rubros(copia));
        assertEquals(antigua, rubros(m.presupuesto()));

        String nuevo = m.obra.req()
                .body(Map.of("contenido", "ESTRUCTURA"))
                .post("/api/v1/proyectos/" + m.obra.proyectoId + "/copias")
                .then()
                .statusCode(201)
                .extract()
                .path("proyecto.id");
        String presupuestoNuevo =
                m.obra.leer("/api/v1/proyectos/" + nuevo + "/presupuestos").getString("[0].presupuestoId");
        assertEquals(antigua, rubros(presupuestoNuevo));
        m.obra.req()
                .body(Map.of(
                        "descripcion",
                        "Sub C",
                        "parentId",
                        m.obra.arbol(presupuestoNuevo).getString("capitulos[0].id")))
                .post("/api/v1/presupuestos/" + presupuestoNuevo + "/capitulos")
                .then()
                .statusCode(201);
        corregida.put("D1", "1.4");
        corregida.put("D2", "1.5");
        assertEquals(corregida, rubros(presupuestoNuevo));
        assertEquals(antigua, rubros(m.presupuesto()));
    }

    @Test
    void el_primer_cambio_en_el_capitulo_corrige_lo_ya_guardado() {
        Mixto m = mixto("p49-guardado@ex.com");
        numerarComoAntes(m.presupuesto());

        rubro(m.obra, m.padre, "D3");

        Map<String, String> r = rubros(m.presupuesto());
        assertEquals(List.of("1.3", "1.4", "1.5"), List.of(r.get("D1"), r.get("D2"), r.get("D3")));
    }

    /** El cronograma y su exportación siguen el ítem: el subcapítulo 1.1 va antes que el rubro 1.3. */
    @Test
    void el_cronograma_sigue_el_orden_de_los_items() {
        String email = "p49-cronograma@ex.com";
        Mixto m = mixto(email);
        m.obra.cronograma(2);
        List<String> orden = List.of("1.1.1", "1.3", "1.4", "2.1", "2.2");

        assertEquals(
                orden,
                m.obra.leer("/api/v1/presupuestos/" + m.presupuesto() + "/cronograma")
                        .getList("actividades.item"));

        long usuario = usuarios.findByEmail(email).orElseThrow().id;
        var hoja = capturaCronograma
                .capture(UUID.fromString(m.presupuesto()), usuario, FormatoExportacion.XLSX, null)
                .projection()
                .sheet();
        assertEquals(orden, hoja.rows().stream().map(f -> f.item()).toList());
        assertEquals(
                List.of("1@0", "1.1@0", "1.2@1", "2@3"),
                hoja.chapters().stream()
                        .map(c -> c.item() + "@" + c.beforeRow())
                        .toList());
    }

    // ─── Obra de ejemplo ───────────────────────────────────────────────────

    /** Capítulo «Obra» con dos subcapítulos y dos rubros directos, y capítulo «Otro» solo con rubros. */
    private record Mixto(ObraApi obra, String padre, String apuD1) {
        String presupuesto() {
            return obra.presupuestoId;
        }
    }

    private Mixto mixto(String email) {
        ObraApi obra = ObraApi.nueva(mailbox, email);
        String material = obra.insumo("MA-1", "MATERIAL", "2.00");
        String padre = obra.capitulo("Obra");
        String otro = obra.capitulo("Otro");
        String a = subcapitulo(obra, padre, "Sub A");
        subcapitulo(obra, padre, "Sub B");
        Map<String, String> destino = new LinkedHashMap<>();
        destino.put("D1", padre);
        destino.put("D2", padre);
        destino.put("A1", a);
        destino.put("O1", otro);
        destino.put("O2", otro);
        String apuD1 = null;
        for (var e : destino.entrySet()) {
            String apu = obra.apu(e.getKey());
            if (apuD1 == null) apuD1 = apu;
            obra.fila(apu, "MATERIAL", material, "1", null);
            obra.rubro(e.getValue(), apu, "1");
        }
        return new Mixto(obra, padre, apuD1);
    }

    private static void rubro(ObraApi obra, String capituloId, String codigo) {
        obra.rubro(capituloId, obra.apu(codigo), "1");
    }

    private String subcapitulo(ObraApi obra, String padreId, String descripcion) {
        obra.req()
                .body(Map.of("descripcion", descripcion, "parentId", padreId))
                .post("/api/v1/presupuestos/" + obra.presupuestoId + "/capitulos")
                .then()
                .statusCode(201);
        return QuarkusTransaction.requiringNew()
                .call(() -> em.createNativeQuery("select cast(c.public_id as text) from capitulo c "
                                + "join presupuesto p on p.id = c.presupuesto_id "
                                + "where cast(p.public_id as text) = ?1 and c.descripcion = ?2")
                        .setParameter(1, obra.presupuestoId)
                        .setParameter(2, descripcion)
                        .getSingleResult()
                        .toString());
    }

    private static void mover(ObraApi obra, String capituloId, String padreId, int orden) {
        Map<String, Object> cuerpo = new HashMap<>();
        cuerpo.put("parentId", padreId);
        cuerpo.put("orden", orden);
        obra.req()
                .body(cuerpo)
                .patch("/api/v1/presupuestos/" + obra.presupuestoId + "/capitulos/" + capituloId + "/mover")
                .then()
                .statusCode(200);
    }

    private static void borrar(ObraApi obra, String ruta) {
        obra.req()
                .delete("/api/v1/presupuestos/" + obra.presupuestoId + ruta)
                .then()
                .statusCode(200);
    }

    // ─── Lectura directa de la base ────────────────────────────────────────

    /** Deja D1 y D2 con los ítems que daba la numeración antigua. */
    private void numerarComoAntes(String presupuestoId) {
        QuarkusTransaction.requiringNew()
                .run(() -> em.createNativeQuery("update rubro r set item = '1.' || substr(r.codigo, 2) "
                                + "from capitulo c join presupuesto p on p.id = c.presupuesto_id "
                                + "where r.capitulo_id = c.id and r.codigo in ('D1', 'D2') "
                                + "and cast(p.public_id as text) = ?1")
                        .setParameter(1, presupuestoId)
                        .executeUpdate());
    }

    private Map<String, String> rubros(String presupuestoId) {
        return mapa(
                "select r.codigo, r.item from rubro r join capitulo c on c.id = r.capitulo_id "
                        + "join presupuesto p on p.id = c.presupuesto_id where cast(p.public_id as text) = ?1",
                presupuestoId);
    }

    private Map<String, String> capitulos(String presupuestoId) {
        return mapa(
                "select c.descripcion, c.item from capitulo c join presupuesto p on p.id = c.presupuesto_id "
                        + "where cast(p.public_id as text) = ?1",
                presupuestoId);
    }

    private Map<String, String> mapa(String sql, String presupuestoId) {
        return QuarkusTransaction.requiringNew().call(() -> {
            Map<String, String> r = new HashMap<>();
            for (Object fila :
                    em.createNativeQuery(sql).setParameter(1, presupuestoId).getResultList()) {
                Object[] f = (Object[]) fila;
                r.put((String) f[0], (String) f[1]);
            }
            return r;
        });
    }

    private void sinRepetidos(String presupuestoId) {
        List<String> items = new java.util.ArrayList<>(rubros(presupuestoId).values());
        items.addAll(capitulos(presupuestoId).values());
        assertEquals(items.size(), items.stream().distinct().count(), () -> "ítems repetidos: " + items);
    }

    /** Ítems esperados de {@code codigos}, seguidos desde {@code primero}, más un rubro de otro capítulo. */
    private static Map<String, String> desde(
            String prefijo, int primero, List<String> codigos, String otro, String itemOtro) {
        Map<String, String> r = new HashMap<>();
        for (int i = 0; i < codigos.size(); i++) r.put(codigos.get(i), prefijo + (primero + i));
        r.put(otro, itemOtro);
        return r;
    }
}
