package ec.uce.propuestas.documento.exportacion;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

import ec.uce.propuestas.documentos.contract.ExportUploadV1;
import ec.uce.propuestas.documentos.contract.StoredObjectV1;
import ec.uce.propuestas.motor.PerfilRedondeo;
import ec.uce.propuestas.motor.ReglaRedondeo;
import ec.uce.propuestas.support.ObraApi;
import ec.uce.propuestas.usuario.auth.RecordingEnviadorCorreo;
import io.quarkus.test.InjectMock;
import io.quarkus.test.junit.QuarkusTest;
import io.restassured.path.json.JsonPath;
import jakarta.inject.Inject;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** El modelo del SERCOP de 2026 pide dos decimales: se avisa de lo que se imprime con más (plan 067). */
@QuarkusTest
class AvisoDecimalesIT {
    private static final String CLAVE = "01900000-0000-7000-8000-00000067%04d";
    private static final ReglaRedondeo TODO_A_2 = PerfilRedondeo.COSTO_HORA_Y_CADA_COSTO_A_2.regla();
    private static final Map<String, String> MENSAJES = Map.of(
            "decimales-por-regla",
            "La regla de redondeo del proyecto deja importes con más de dos decimales; el modelo del SERCOP de 2026"
                    + " pide dos",
            "decimales-por-insumos",
            "Hay tarifas o precios de insumos con más de dos decimales; el modelo del SERCOP de 2026 pide dos");

    @Inject
    RecordingEnviadorCorreo mailbox;

    @InjectMock
    RemoteExportUploadGateway uploads;

    /** 5.61 × 1.333 = 7.47813: la regla por defecto deja entero el total del rubro. */
    @Test
    void la_regla_por_defecto_avisa_en_el_presupuesto_si_la_cantidad_deja_mas_decimales() {
        ObraApi obra = obra("aviso-defecto@ex.com", "MATERIAL", "5.61", "1", "1.333");
        assertEquals(List.of("decimales-por-regla"), avisos(obra, "presupuesto"));
        // En el APU, 1 × 5.61 no pasa de dos.
        assertEquals(List.of(), avisos(obra, "apus"));
    }

    @Test
    void con_dos_decimales_exactos_no_hay_aviso() {
        ObraApi obra = obra("aviso-ninguno@ex.com", "MATERIAL", "5.61", "1", "3");
        assertEquals(List.of(), avisos(obra, "presupuesto"));
        assertEquals(List.of(), avisos(obra, "apus"));
    }

    /** 1.5 × 5.25 = 7.875: la regla por defecto no redondea el costo hora. */
    @Test
    void el_costo_hora_sin_redondear_es_de_la_regla_y_solo_sale_en_el_apu() {
        ObraApi obra = obra("aviso-hora@ex.com", "MANO_OBRA", "5.25", "1.5", "1");
        assertEquals(List.of("decimales-por-regla"), avisos(obra, "apus"));
        assertEquals(List.of(), avisos(obra, "presupuesto"));
        cambiarRegla(obra, TODO_A_2);
        assertEquals(List.of(), avisos(obra, "apus"));
    }

    /** Ni la cantidad del rubro ni la del insumo ni el rendimiento cuentan, tengan los decimales que tengan. */
    @Test
    void con_todo_a_dos_las_cantidades_con_seis_decimales_no_avisan() {
        ObraApi obra = obra("aviso-cantidad@ex.com", "MANO_OBRA", "5.25", "1.234567", "0.123456");
        cambiarRegla(obra, TODO_A_2);
        assertEquals(List.of(), avisos(obra, "presupuesto"));
        assertEquals(List.of(), avisos(obra, "apus"));
    }

    @Test
    void un_precio_importado_con_mas_decimales_avisa_solo_en_los_apus() {
        ObraApi obra = obra("aviso-insumo@ex.com", "MATERIAL", "5.61", "1", "1.333");
        importar(obra, "5.612345");
        cambiarRegla(obra, TODO_A_2);
        assertEquals(List.of(), avisos(obra, "presupuesto"));
        assertEquals(List.of("decimales-por-insumos"), avisos(obra, "apus"));
    }

    @Test
    void las_dos_causas_salen_juntas_y_no_cambian_lo_que_se_envia() {
        ObraApi obra = obra("aviso-ambas@ex.com", "MATERIAL", "5.61", "1", "1.333");
        importar(obra, "5.6123");
        cambiarRegla(obra, PerfilRedondeo.PRECIO_A_5.regla());
        obra.req()
                .body(Map.of(
                        "porcentajeIndirecto", "0.1234",
                        "ciIndividualHabilitado", false,
                        "politicaOverrides", "PRESERVAR"))
                .put("/api/v1/proyectos/" + obra.proyectoId + "/ci")
                .then()
                .statusCode(200);
        assertEquals(List.of("decimales-por-regla", "decimales-por-insumos"), avisos(obra, "apus"));
        assertEquals(List.of("decimales-por-regla"), avisos(obra, "presupuesto"));
    }

    /** Códigos del aviso previo, tras comprobar que no bloquea y que al exportar salen los mismos. */
    private List<String> avisos(ObraApi obra, String documento) {
        String ruta = "/api/v1/documentos/" + documento + "/" + obra.presupuestoId;
        JsonPath previo = obra.leer(ruta + "/preflight?formato=pdf");
        assertTrue(previo.getBoolean("exportable"), previo.prettify());
        when(uploads.upload(any(ExportUploadV1.class))).thenAnswer(inv -> {
            ExportUploadV1 envio = inv.getArgument(0);
            return new StoredObjectV1(envio.key(), 10, "A".repeat(43) + "=", "application/pdf", envio.filename());
        });
        JsonPath exportado = obra.req()
                .header("Idempotency-Key", clave())
                .body("{\"formato\":\"pdf\"}")
                .post(ruta + "/exportaciones")
                .then()
                .statusCode(200)
                .extract()
                .jsonPath();
        List<Map<String, Object>> avisos = previo.getList("warnings");
        assertEquals(avisos, exportado.getList("warnings"));
        // Un cambio de total añade además el de cronograma desactualizado.
        var decimales = avisos.stream()
                .filter(a -> !"cronograma-desactualizado".equals(a.get("codigo")))
                .toList();
        for (var aviso : decimales) {
            assertEquals(MENSAJES.get(aviso.get("codigo")), aviso.get("mensaje"));
            assertEquals(List.of(), aviso.get("rubros"));
        }
        return decimales.stream().map(a -> (String) a.get("codigo")).toList();
    }

    private static int claves;

    private static String clave() {
        return CLAVE.formatted(++claves);
    }

    /** Un rubro con un APU de una fila, y su cronograma. */
    private ObraApi obra(String email, String tipo, String precio, String cantidadInsumo, String cantidadRubro) {
        ObraApi obra = ObraApi.nueva(mailbox, email);
        String apu = obra.apu("A1");
        boolean porHora = tipo.equals("MANO_OBRA");
        obra.fila(apu, tipo, obra.insumo("I-1", tipo, precio), cantidadInsumo, porHora ? "0.333333" : null);
        obra.rubro(obra.capitulo("Obra"), apu, cantidadRubro);
        obra.cronograma(2);
        return obra;
    }

    private static void importar(ObraApi obra, String precio) {
        obra.importarInsumos("codigo,tipo,descripcion,unidad,precio\nI-1,MATERIAL,Insumo I-1,kg," + precio + "\n")
                .then()
                .statusCode(200);
    }

    private static void cambiarRegla(ObraApi obra, ReglaRedondeo regla) {
        Map<String, Object> puntos = new LinkedHashMap<>();
        puntos.put("costoHora", regla.costoHora());
        puntos.put("costoFila", regla.costoFila());
        puntos.put("subtotales", regla.subtotales());
        puntos.put("costoDirecto", regla.costoDirecto());
        puntos.put("costoIndirecto", regla.costoIndirecto());
        puntos.put("precioUnitario", regla.precioUnitario());
        puntos.put("renglon", regla.renglon());
        puntos.put("empates", regla.empates().name());
        obra.req()
                .body(Map.of(
                        "porcentajeHerramientaMenor", "0.0500",
                        "porcentajeIndirecto", "0.0000",
                        "iva", "0.1500",
                        "moneda", "USD",
                        "reglaRedondeo", puntos))
                .put("/api/v1/proyectos/" + obra.proyectoId + "/parametros")
                .then()
                .statusCode(200);
    }
}
