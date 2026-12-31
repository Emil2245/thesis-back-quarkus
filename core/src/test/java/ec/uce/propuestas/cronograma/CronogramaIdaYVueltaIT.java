package ec.uce.propuestas.cronograma;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

import ec.uce.propuestas.motor.PerfilRedondeo;
import ec.uce.propuestas.motor.ReglaRedondeo;
import ec.uce.propuestas.support.ObraApi;
import ec.uce.propuestas.usuario.auth.RecordingEnviadorCorreo;
import io.quarkus.test.junit.QuarkusTest;
import io.restassured.path.json.JsonPath;
import jakarta.inject.Inject;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Plan 051 — volver a los mismos parámetros devuelve los mismos avances y montos, pase lo que pase en medio. */
@QuarkusTest
class CronogramaIdaYVueltaIT {

    private static final int RUBROS = 40;
    private static final int PERIODOS = 7;
    private static final Map<String, Object> CADA_COSTO = regla(PerfilRedondeo.CADA_COSTO_A_2.regla());

    @Inject
    RecordingEnviadorCorreo mailbox;

    private ObraApi obra;
    private String capitulo;
    private String cronograma;
    private String insumoComun;
    private final Map<String, String> insumos = new HashMap<>();

    @Test
    void ida_y_vuelta_por_indirectos_regla_insumo_y_cantidad() {
        montar("p51-caminos@ex.com");
        String inicial = vistas(obra.presupuestoId);

        for (int i = 0; i < 3; i++) {
            parametros("0.2100", CADA_COSTO);
            assertNotEquals(inicial, vistas(obra.presupuestoId));
            parametros("0.2000", CADA_COSTO);
            assertEquals(inicial, vistas(obra.presupuestoId), "indirectos, vuelta " + i);

            parametros("0.2000", regla(new ReglaRedondeo(null, 4, null, null, 4, 4, null)));
            obra.cambiarPrecio(insumoComun, "9.87").then().statusCode(200);
            parametros("0.1300", CADA_COSTO);
            obra.cambiarPrecio(insumoComun, "3.33").then().statusCode(200);
            parametros("0.2000", CADA_COSTO);
            assertEquals(inicial, vistas(obra.presupuestoId), "regla e insumo, vuelta " + i);

            cantidad("R7", "123.45");
            cantidad("R7", "8");
            assertEquals(inicial, vistas(obra.presupuestoId), "cantidad, vuelta " + i);
        }
        cuadra();
    }

    @Test
    void una_edicion_entre_recalculos_es_el_nuevo_punto_de_partida() {
        montar("p51-edicion@ex.com");
        parametros("0.2100", CADA_COSTO);
        Map<String, Object> actividad = actividad("R3");
        BigDecimal peso = new BigDecimal((String) actividad.get("pesoPonderado"));
        BigDecimal parte = peso.divide(BigDecimal.valueOf(3), 8, RoundingMode.DOWN);
        programar(
                "R3",
                Map.of(
                        "operacion",
                        "REEMPLAZAR_AVANCES",
                        "avancePorPeriodo",
                        Map.of(
                                "2",
                                parte.toPlainString(),
                                "5",
                                peso.subtract(parte).toPlainString())));
        // R4 queda programado solo a medias.
        programar("R4", Map.of("operacion", "REEMPLAZAR_AVANCES", "avancePorPeriodo", Map.of("1", "0.10000000")));
        String editado = vistas(obra.presupuestoId);

        for (int i = 0; i < 3; i++) {
            parametros("0.1700", CADA_COSTO);
            parametros("0.2500", CADA_COSTO);
            parametros("0.2100", CADA_COSTO);
            assertEquals(editado, vistas(obra.presupuestoId), "vuelta " + i);
        }
        assertEquals("0.10000000", avances("R4").get("1"));

        // Acortar el cronograma quita períodos: también es una edición.
        obra.req()
                .body(Map.of("unidadTiempo", "MES", "numeroPeriodos", 5, "confirmarPerdida", true))
                .put("/api/v1/cronogramas/" + cronograma + "/configuracion")
                .then()
                .statusCode(200);
        String acortado = vistas(obra.presupuestoId);
        parametros("0.3300", CADA_COSTO);
        parametros("0.2100", CADA_COSTO);
        assertEquals(acortado, vistas(obra.presupuestoId));
        assertEquals(5, avances("R9").size());
    }

    @Test
    void un_peso_que_pasa_por_cero_recupera_su_reparto() {
        montar("p51-cero@ex.com");
        BigDecimal peso = new BigDecimal((String) actividad("R5").get("pesoPonderado"));
        BigDecimal parte = peso.divide(BigDecimal.TEN, 8, RoundingMode.DOWN);
        programar(
                "R5",
                Map.of(
                        "operacion",
                        "REEMPLAZAR_AVANCES",
                        "avancePorPeriodo",
                        Map.of(
                                "1",
                                parte.toPlainString(),
                                "2",
                                peso.subtract(parte).toPlainString())));
        String inicial = vistas(obra.presupuestoId);
        String precio = precioDe(5);

        aCero("R5");
        obra.cambiarPrecio(insumos.get("R5"), precio).then().statusCode(200);
        assertEquals(inicial, vistas(obra.presupuestoId));

        // Mover el segmento mientras el peso es cero cambia los meses, no las proporciones.
        aCero("R5");
        programar("R5", Map.of("operacion", "MOVER_SEGMENTO", "inicio", 1, "fin", 2, "delta", 3));
        assertEquals("0.00000000", avances("R5").get("4"));
        obra.cambiarPrecio(insumos.get("R5"), precio).then().statusCode(200);
        assertEquals(
                Map.of("4", parte.toPlainString(), "5", peso.subtract(parte).toPlainString()), avances("R5"));
    }

    @Test
    void la_copia_de_una_version_conserva_el_reparto_de_partida() {
        montar("p51-copia@ex.com");
        List<String> inicial = importes(obra.presupuestoId);
        parametros("0.2100", CADA_COSTO);
        parametros("0.1900", CADA_COSTO);

        String copia = obra.duplicarVersion();
        assertEquals(importes(obra.presupuestoId), importes(copia));

        parametros("0.2000", CADA_COSTO);
        assertEquals(inicial, importes(obra.presupuestoId));
        assertEquals(inicial, importes(copia));
    }

    // ── obra ──────────────────────────────────────────────────────────────

    /** Muchos rubros pequeños de precios distintos en un cronograma de 7 meses, con %CI 20. */
    private void montar(String email) {
        obra = ObraApi.nueva(mailbox, email);
        insumoComun = obra.insumo("COMUN", "MATERIAL", "3.33");
        capitulo = obra.capitulo("Obra");
        for (int i = 1; i <= RUBROS; i++) {
            String codigo = "R" + i;
            insumos.put(codigo, obra.insumo("I" + i, "MATERIAL", precioDe(i)));
            String apu = obra.apu(codigo);
            obra.fila(apu, "MATERIAL", insumos.get(codigo), "0.1", null);
            if (i % 3 == 0) obra.fila(apu, "MATERIAL", insumoComun, "0.7", null);
            obra.rubro(capitulo, apu, String.valueOf(1 + i % 11));
        }
        parametros("0.2000", CADA_COSTO);
        cronograma = obra.cronograma(PERIODOS);
    }

    private static String precioDe(int i) {
        return BigDecimal.valueOf(713L * i % 997 + 100, 2).toPlainString();
    }

    private void aCero(String codigo) {
        // 0.1 × 0.01 se redondea a 0.00.
        obra.cambiarPrecio(insumos.get(codigo), "0.01").then().statusCode(200);
        assertEquals("0.00000000", actividad(codigo).get("pesoPonderado"));
    }

    private void parametros(String indirectos, Map<String, Object> regla) {
        obra.req()
                .body(Map.of(
                        "porcentajeIndirecto",
                        indirectos,
                        "ciIndividualHabilitado",
                        false,
                        "politicaOverrides",
                        "PRESERVAR"))
                .put("/api/v1/proyectos/" + obra.proyectoId + "/ci")
                .then()
                .statusCode(200);
        obra.req()
                .body(Map.of(
                        "porcentajeHerramientaMenor", "0.0500",
                        "porcentajeIndirecto", indirectos,
                        "iva", "0.1500",
                        "moneda", "USD",
                        "reglaRedondeo", regla))
                .put("/api/v1/proyectos/" + obra.proyectoId + "/parametros")
                .then()
                .statusCode(200);
    }

    private static Map<String, Object> regla(ReglaRedondeo r) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("costoHora", r.costoHora());
        m.put("costoFila", r.costoFila());
        m.put("subtotales", r.subtotales());
        m.put("costoDirecto", r.costoDirecto());
        m.put("costoIndirecto", r.costoIndirecto());
        m.put("precioUnitario", r.precioUnitario());
        m.put("renglon", r.renglon());
        m.put("empates", r.empates().name());
        return m;
    }

    private void cantidad(String codigo, String valor) {
        List<Map<String, Object>> rubros = obra.arbol(obra.presupuestoId).getList("capitulos[0].rubros");
        String id = (String) rubros.stream()
                .filter(r -> codigo.equals(r.get("codigo")))
                .findFirst()
                .orElseThrow()
                .get("id");
        obra.cambiarCantidad(capitulo, id, valor).then().statusCode(200);
    }

    private void programar(String codigo, Map<String, Object> cuerpo) {
        obra.req()
                .body(cuerpo)
                .patch("/api/v1/cronogramas/" + cronograma + "/actividades/"
                        + actividad(codigo).get("id"))
                .then()
                .statusCode(200);
    }

    // ── lectura ───────────────────────────────────────────────────────────

    private Map<String, Object> actividad(String codigo) {
        List<Map<String, Object>> actividades = obra.leer("/api/v1/presupuestos/" + obra.presupuestoId + "/cronograma")
                .getList("actividades");
        return actividades.stream()
                .filter(a -> codigo.equals(a.get("codigo")))
                .findFirst()
                .orElseThrow();
    }

    @SuppressWarnings("unchecked")
    private Map<String, String> avances(String codigo) {
        return (Map<String, String>) actividad(codigo).get("avancePorPeriodo");
    }

    /** Las vistas enteras: pesos, avances, montos por rubro y por mes, y si está desactualizado. */
    private String vistas(String presupuesto) {
        String id =
                obra.leer("/api/v1/presupuestos/" + presupuesto + "/cronograma").getString("id");
        return obra.req()
                .get("/api/v1/cronogramas/" + id + "/vistas")
                .then()
                .statusCode(200)
                .extract()
                .asString();
    }

    private List<String> importes(String presupuesto) {
        JsonPath v = new JsonPath(vistas(presupuesto));
        List<String> todo = new ArrayList<>(v.getList("valorizado.periodos.montoParcial", String.class));
        v.getList("gantt.cronograma.actividades.avancePorPeriodo").forEach(a -> todo.add(a.toString()));
        return todo;
    }

    private void cuadra() {
        JsonPath v = new JsonPath(vistas(obra.presupuestoId));
        BigDecimal meses = v.getList("valorizado.periodos.montoParcial", String.class).stream()
                .map(BigDecimal::new)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal total = new BigDecimal(v.getString("valorizado.totales.montoTotalGeneral"));
        assertEquals(0, meses.compareTo(total.setScale(2, RoundingMode.HALF_UP)));
    }
}
