package ec.uce.propuestas.apu.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import ec.uce.propuestas.common.ItemJerarquico;
import ec.uce.propuestas.support.ObraApi;
import ec.uce.propuestas.usuario.auth.RecordingEnviadorCorreo;
import io.quarkus.test.junit.QuarkusTest;
import io.restassured.path.json.JsonPath;
import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import java.util.stream.IntStream;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.Test;

/** La lista de APU sigue el orden del presupuesto en todas las páginas, y los APU sin rubro van al final. */
@QuarkusTest
class ApuListaOrdenadaIT {

    @Inject
    RecordingEnviadorCorreo mailbox;

    @Inject
    EntityManager em;

    @Test
    void sigue_el_orden_del_presupuesto_sin_repetir_ni_omitir_y_no_cambia_al_editar() {
        ObraApi obra = ObraApi.nueva(mailbox, "apu-orden@ex.com");
        String primero = obra.capitulo("Primero");
        String subA = subcapitulo(obra, primero, "Sub A");
        String subB = subcapitulo(obra, primero, "Sub B");
        String segundo = obra.capitulo("Segundo");

        // 1.1.1 … 1.1.12, 1.2.1 … 1.2.3, 1.3 (rubro directo) y 2.1 … 2.11.
        List<String> esperado = new ArrayList<>();
        IntStream.rangeClosed(1, 12).forEach(i -> esperado.add("A" + i));
        IntStream.rangeClosed(1, 3).forEach(i -> esperado.add("B" + i));
        esperado.add("D1");
        IntStream.rangeClosed(1, 11).forEach(i -> esperado.add("S" + i));

        // Los APU se crean barajados, y los dos primeros se quedan sin rubro.
        List<String> creados = new ArrayList<>(esperado);
        Collections.shuffle(creados, new Random(7));
        String suelto1 = obra.apu("Z-suelto");
        obra.apu("A-suelto");
        Map<String, String> ids = new HashMap<>();
        creados.forEach(c -> ids.put(c, obra.apu(c)));
        for (String codigo : esperado) {
            String capitulo = switch (codigo.charAt(0)) {
                case 'A' -> subA;
                case 'B' -> subB;
                case 'D' -> primero;
                default -> segundo;
            };
            obra.rubro(capitulo, ids.get(codigo), "1");
        }
        esperado.add("Z-suelto");
        esperado.add("A-suelto");

        assertEquals(esperado, porPaginas(obra, "", 4));
        assertEquals(esperado, porPaginas(obra, "", 100));
        assertEquals(esperado, porPaginas(obra, "&q=apu", 4), "con búsqueda");

        for (String id : List.of(ids.get("A2"), ids.get("S10"), suelto1)) {
            obra.req()
                    .body(Map.of("descripcion", "APU editado"))
                    .patch("/api/v1/apus/" + id)
                    .then()
                    .statusCode(200);
        }
        assertEquals(esperado, porPaginas(obra, "", 4), "tras editar");
        assertEquals(esperado, porPaginas(obra, "&q=apu", 4), "tras editar, con búsqueda");
        assertEquals(List.of("A2", "S10", "Z-suelto"), porPaginas(obra, "&q=editado", 2));

        List<Boolean> vinculados = obra.leer(ruta(obra) + "?size=100").getList("items.vinculado");
        assertEquals(27, vinculados.stream().filter(v -> v).count());
        assertEquals(List.of(false, false), vinculados.subList(27, 29));
    }

    @Test
    void el_orden_de_la_base_es_el_de_ItemJerarquico() {
        List<String> items = List.of("10", "1.2", "1", "1.10", "2.1.1", "0", "1.2.3", "2", "1.09", "100.1", "A", "1.A");
        List<String> esperado = new ArrayList<>(items);
        esperado.sort(ItemJerarquico.ORDEN);
        assertEquals(
                esperado,
                em.createNativeQuery(
                                "select i from unnest(cast(:items as text[])) i order by "
                                        + ItemJerarquico.ordenSql("i"),
                                String.class)
                        .setParameter("items", "{" + String.join(",", items) + "}")
                        .getResultList());
    }

    @Test
    void el_numero_de_consultas_no_crece_con_la_pagina() {
        ObraApi obra = ObraApi.nueva(mailbox, "apu-consultas@ex.com");
        IntStream.rangeClosed(1, 12).forEach(i -> obra.apu("C" + i));

        long pagina2 = consultas(obra, 2);
        assertTrue(pagina2 > 0);
        assertEquals(pagina2, consultas(obra, 12));
    }

    private long consultas(ObraApi obra, int size) {
        Statistics s = em.getEntityManagerFactory().unwrap(SessionFactory.class).getStatistics();
        boolean activas = s.isStatisticsEnabled();
        s.setStatisticsEnabled(true);
        try {
            s.clear();
            assertEquals(
                    size,
                    obra.leer(ruta(obra) + "?size=" + size).getList("items").size());
            return s.getPrepareStatementCount();
        } finally {
            s.setStatisticsEnabled(activas);
        }
    }

    private static String ruta(ObraApi obra) {
        return "/api/v1/presupuestos/" + obra.presupuestoId + "/apus";
    }

    private static List<String> porPaginas(ObraApi obra, String filtro, int size) {
        List<String> codigos = new ArrayList<>();
        for (int page = 0; ; page++) {
            JsonPath p = obra.leer(ruta(obra) + "?page=" + page + "&size=" + size + filtro);
            List<String> items = p.getList("items.codigo");
            if (items.isEmpty()) return codigos;
            codigos.addAll(items);
        }
    }

    private static String subcapitulo(ObraApi obra, String padre, String descripcion) {
        obra.req()
                .body(Map.of("descripcion", descripcion, "parentId", UUID.fromString(padre)))
                .post("/api/v1/presupuestos/" + obra.presupuestoId + "/capitulos")
                .then()
                .statusCode(201);
        List<Map<String, Object>> hijos = obra.arbol(obra.presupuestoId).getList("capitulos[0].subcapitulos");
        return (String) hijos.get(hijos.size() - 1).get("id");
    }
}
