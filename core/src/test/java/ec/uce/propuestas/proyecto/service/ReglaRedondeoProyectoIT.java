package ec.uce.propuestas.proyecto.service;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.equalTo;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import ec.uce.propuestas.cronograma.export.CronogramaCaptureService;
import ec.uce.propuestas.cronograma.export.FormatoExportacion;
import ec.uce.propuestas.documento.exportacion.CapturaDocumentoService;
import ec.uce.propuestas.documento.exportacion.DocumentoContratoMapper;
import ec.uce.propuestas.documento.exportacion.OpcionesDocumento;
import ec.uce.propuestas.motor.PerfilRedondeo;
import ec.uce.propuestas.motor.ReglaRedondeo;
import ec.uce.propuestas.support.ObraApi;
import ec.uce.propuestas.usuario.UsuarioRepository;
import ec.uce.propuestas.usuario.auth.RecordingEnviadorCorreo;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.junit.QuarkusTest;
import io.restassured.path.json.JsonPath;
import io.restassured.path.json.config.JsonPathConfig;
import io.restassured.response.Response;
import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** Plan 048 — regla de redondeo por proyecto: API, recálculo, precio a 5 decimales y porcentajes a 6. */
@QuarkusTest
class ReglaRedondeoProyectoIT {

    private static final String CI = "0.127998";

    @Inject
    RecordingEnviadorCorreo mailbox;

    @Inject
    UsuarioRepository usuarios;

    @Inject
    CapturaDocumentoService captura;

    @Inject
    EntityManager em;

    @Inject
    CronogramaCaptureService capturaCronograma;

    @Test
    void un_proyecto_nuevo_usa_la_regla_por_defecto_y_la_muestra_completa() {
        ObraApi obra = nueva("p48-defecto@ex.com");

        JsonPath p = parametros(obra);

        assertEquals("CADA_COSTO_A_2", p.getString("perfilRedondeo"));
        Map<String, Object> regla = p.getMap("reglaRedondeo");
        assertEquals(cuerpo(PerfilRedondeo.CADA_COSTO_A_2.regla()), regla);
    }

    @Test
    void el_catalogo_es_publico_y_sus_reglas_sirven_para_el_put() {
        JsonPath catalogo = given().get("/api/v1/config/perfiles-redondeo")
                .then()
                .statusCode(200)
                .extract()
                .jsonPath();
        assertEquals(
                List.of(
                        "CADA_COSTO_A_2",
                        "COSTO_HORA_Y_CADA_COSTO_A_2",
                        "FILAS_A_4",
                        "SOLO_PRECIO_FINAL",
                        "ESCALONADO_4_3_2",
                        "PRECIO_A_5"),
                catalogo.getList("codigo"));
        assertEquals(List.of(true, false, false, false, false, false), catalogo.getList("porDefecto"));

        ObraApi obra = nueva("p48-catalogo@ex.com");
        for (int i = 0; i < 6; i++) {
            Map<String, Object> regla = catalogo.getMap("[" + i + "].reglaRedondeo");
            assertEquals(8, regla.size());
            cambiarRegla(obra, regla)
                    .then()
                    .statusCode(200)
                    .body("perfilRedondeo", equalTo(catalogo.getString("[" + i + "].codigo")));
        }
        cambiarRegla(obra, cuerpo(new ReglaRedondeo(3, 3, 3, 3, 3, 3, 3)))
                .then()
                .statusCode(200)
                .body("perfilRedondeo", equalTo("PERSONALIZADO"));
    }

    /**
     * Mano de obra 0.9986 × 5.28 = 5.272608; material 2.412 × 5.61 = 13.53132; HM 5 %, CI 12.7998 %, 10.5 u.
     *
     * <pre>
     * Cada costo a 2: 5.27 + 0.26 + 13.53 = 19.06; CI 2.43964188 → 2.44; precio 21.50; 225.75
     * Precio a 5:     CD 19.06; CI 2.43964188; CT 21.49964188; precio 21.49964; 10.5 × 21.49964 = 225.74622
     * Solo el precio: CD 19.0675584; CI 2.4406093400832; CT 21.5081677400832; precio 21.51; 225.855
     * </pre>
     */
    @Test
    void cambiar_la_regla_recalcula_todas_las_versiones_y_todas_las_rutas_dan_el_mismo_precio() {
        String email = "p48-recalculo@ex.com";
        ObraApi obra = nueva(email);
        String apu = obraDeEjemplo(obra);
        obra.cronograma(3);
        String copia = obra.duplicarVersion();
        long usuario = usuarios.findByEmail(email).orElseThrow().id;
        comprobar(obra, copia, apu, usuario, "19.06", "21.50", "21.50", "225.75", 2);

        cambiarRegla(obra, cuerpo(PerfilRedondeo.PRECIO_A_5.regla())).then().statusCode(200);
        // Lo guardado lleva 6 decimales; el precio se redondeó desde el costo exacto.
        comprobar(obra, copia, apu, usuario, "19.06", "21.499642", "21.49964", "225.74622", 5);

        cambiarRegla(obra, cuerpo(PerfilRedondeo.SOLO_PRECIO_FINAL.regla()))
                .then()
                .statusCode(200);
        comprobar(obra, copia, apu, usuario, "19.067558", "21.508168", "21.51", "225.855", 2);

        cambiarRegla(obra, cuerpo(PerfilRedondeo.CADA_COSTO_A_2.regla())).then().statusCode(200);
        comprobar(obra, copia, apu, usuario, "19.06", "21.50", "21.50", "225.75", 2);
    }

    @Test
    void con_costo_hora_redondeado_el_desglose_parte_de_el() {
        ObraApi obra = nueva("p48-hora@ex.com");
        String apu = obra.apu("A1");
        obra.fila(apu, "MANO_OBRA", obra.insumo("MO-1", "MANO_OBRA", "4.09"), "1.001", "0.5");
        cambiarRegla(obra, cuerpo(PerfilRedondeo.COSTO_HORA_Y_CADA_COSTO_A_2.regla()))
                .then()
                .statusCode(200);

        JsonPath linea = leer(obra, "/api/v1/apus/" + apu + "/calculo");
        String mo = "secciones.find { it.tipo == 'MANO_OBRA' }.lineas[0].";

        // 1.001 × 4.09 = 4.09409 → 4.09; 4.09 × 0.5 = 2.045 → 2.05
        igual("4.09", linea.getString(mo + "costoHora"));
        assertEquals("4.090000 × 0.500000", linea.getString(mo + "operacion"));
        igual("2.05", linea.getString(mo + "resultado"));
    }

    @Test
    void cambiar_la_regla_no_toca_otro_proyecto_del_mismo_usuario() {
        ObraApi obra = nueva("p48-ajeno@ex.com");
        obraDeEjemplo(obra);
        ObraApi otra = conCincoPorCiento(ObraApi.conToken(obra.token));
        obraDeEjemplo(otra);

        cambiarRegla(obra, cuerpo(PerfilRedondeo.PRECIO_A_5.regla())).then().statusCode(200);

        igual("225.75", otra.arbol(otra.presupuestoId).getString("totalGeneral"));
        assertEquals("CADA_COSTO_A_2", parametros(otra).getString("perfilRedondeo"));
    }

    @Test
    void valores_invalidos_responden_400_y_no_cambian_nada() {
        ObraApi obra = nueva("p48-invalidos@ex.com");
        obraDeEjemplo(obra);

        rechaza(obra, "costoFila", 1, "costoFila admite de 2 a 5 decimales");
        rechaza(obra, "renglon", 6, "renglon admite de 2 a 5 decimales");
        rechaza(obra, "subtotales", 2.5, "subtotales debe ser un número entero");
        rechaza(obra, "costoHora", 99999999999L, "costoHora debe ser un número entero");
        rechaza(obra, "precioUnitario", null, "precioUnitario necesita un número de decimales");
        Map<String, Object> incompleta = cuerpo(PerfilRedondeo.CADA_COSTO_A_2.regla());
        incompleta.remove("costoFila");
        cambiarRegla(obra, incompleta)
                .then()
                .statusCode(400)
                .body("codigo", equalTo("validacion"))
                .body("mensaje", containsString("falta costoFila"));
        Map<String, Object> texto = cuerpo(PerfilRedondeo.CADA_COSTO_A_2.regla());
        texto.put("costoFila", "dos");
        cambiarRegla(obra, texto).then().statusCode(400);
        rechaza(obra, "empates", "DOWN", "empates admite HALF_UP o HALF_EVEN");
        rechaza(obra, "empates", null, "falta empates");

        assertEquals("CADA_COSTO_A_2", parametros(obra).getString("perfilRedondeo"));
        igual("225.75", obra.arbol(obra.presupuestoId).getString("totalGeneral"));
    }

    @Test
    void guardar_parametros_sin_la_regla_conserva_la_que_habia() {
        ObraApi obra = nueva("p48-omitida@ex.com");
        cambiarRegla(obra, cuerpo(PerfilRedondeo.ESCALONADO_4_3_2.regla()))
                .then()
                .statusCode(200);

        obra.cambiarHerramientaMenor("0.0600").then().statusCode(200);

        assertEquals("ESCALONADO_4_3_2", parametros(obra).getString("perfilRedondeo"));
    }

    @Test
    void los_porcentajes_guardan_y_devuelven_6_decimales() {
        ObraApi obra = nueva("p48-porcentaje@ex.com");
        String apu = obra.apu("A1");
        cambiarCi(obra, CI, true).then().statusCode(200).body("porcentajeIndirecto.toString()", equalTo(CI));
        assertEquals(
                CI, leer(obra, "/api/v1/proyectos/" + obra.proyectoId + "/ci").getString("porcentajeIndirecto"));
        assertEquals(CI, parametros(obra).getString("porcentajeIndirecto"));

        // Los de 4 decimales se siguen devolviendo con 4, no con 6.
        assertEquals(
                new BigDecimal("0.0500"),
                new BigDecimal(obra.req()
                        .get("/api/v1/proyectos/" + obra.proyectoId + "/parametros")
                        .asString()
                        .replaceAll(".*\"porcentajeHerramientaMenor\":([0-9.]+).*", "$1")));

        obra.req().body("0.051234").patch("/api/v1/apus/" + apu + "/porcentaje-herramienta-menor");
        obra.req().body("0.098765").patch("/api/v1/apus/" + apu + "/porcentaje-indirecto");
        JsonPath leido = leer(obra, "/api/v1/apus/" + apu);
        assertEquals("0.051234", leido.getString("porcentajeHerramientaMenor"));
        assertEquals("0.098765", leido.getString("porcentajeIndirecto"));

        cambiarCi(obra, "0.1279981", true).then().statusCode(400).body("codigo", equalTo("validacion"));
        obra.req()
                .body("0.0512341")
                .patch("/api/v1/apus/" + apu + "/porcentaje-herramienta-menor")
                .then()
                .statusCode(400)
                .body("mensaje", containsString("6 decimales"));
        obra.req()
                .body("0.0987651")
                .patch("/api/v1/apus/" + apu + "/porcentaje-indirecto")
                .then()
                .statusCode(400)
                .body("mensaje", containsString("6 decimales"));
    }

    @Test
    void copiar_la_estructura_lleva_la_regla_y_el_mismo_precio_en_apu_y_rubro() {
        ObraApi obra = nueva("p48-copia@ex.com");
        obraDeEjemplo(obra);
        cambiarRegla(obra, cuerpo(PerfilRedondeo.PRECIO_A_5.regla().conEmpates(RoundingMode.HALF_EVEN)))
                .then()
                .statusCode(200);
        String nuevo = obra.req()
                .body(Map.of("contenido", "ESTRUCTURA"))
                .post("/api/v1/proyectos/" + obra.proyectoId + "/copias")
                .then()
                .statusCode(201)
                .extract()
                .path("proyecto.id");

        JsonPath p = leer(obra, "/api/v1/proyectos/" + nuevo + "/parametros");
        assertEquals("PRECIO_A_5", p.getString("perfilRedondeo"));
        assertEquals("HALF_EVEN", p.getString("reglaRedondeo.empates"));
        assertEquals(CI, p.getString("porcentajeIndirecto"));
        String presupuesto =
                leer(obra, "/api/v1/proyectos/" + nuevo + "/presupuestos").getString("[0].presupuestoId");
        String apu = obra.req()
                .body(Map.of("codigo", "A2", "descripcion", "APU A2", "unidad", "u"))
                .post("/api/v1/presupuestos/" + presupuesto + "/apus")
                .then()
                .statusCode(201)
                .extract()
                .path("id");
        String insumo = obra.req()
                .body(Map.of(
                        "codigo", "MT-9",
                        "tipo", "MATERIAL",
                        "descripcion", "Material",
                        "unidad", "kg",
                        "precioUnitario", "5.61"))
                .post("/api/v1/proyectos/" + nuevo + "/insumos")
                .then()
                .statusCode(201)
                .extract()
                .path("id");
        obra.fila(apu, "MATERIAL", insumo, "2.412", null);
        String capitulo = obra.arbol(presupuesto).getString("capitulos[0].id");
        obra.req()
                .body(Map.of("apuId", apu, "cantidad", "1"))
                .post("/api/v1/presupuestos/" + presupuesto + "/capitulos/" + capitulo + "/rubros")
                .then()
                .statusCode(201);

        // 2.412 × 5.61 = 13.53132 → 13.53; × 1.127998 = 15.26181294 → 15.26181
        igual("15.26181", leer(obra, "/api/v1/apus/" + apu).getString("precioUnitario"));
        igual("15.26181", obra.arbol(presupuesto).getString("capitulos[0].rubros[1].precioUnitario"));
    }

    /** Material 12.34 y CI 25 %: costo 15.425; precio 15.43 hacia arriba y 15.42 al par. */
    @Test
    void cambiar_el_modo_de_empate_recalcula_y_no_cambia_el_perfil() {
        ObraApi obra = nueva("p48-empates@ex.com");
        String apu = obra.apu("A1");
        obra.fila(apu, "MATERIAL", obra.insumo("MT-1", "MATERIAL", "12.34"), "1", null);
        obra.rubro(obra.capitulo("Obra"), apu, "3");
        cambiarCi(obra, "0.25", false).then().statusCode(200);
        ReglaRedondeo regla = PerfilRedondeo.SOLO_PRECIO_FINAL.regla();
        cambiarRegla(obra, cuerpo(regla)).then().statusCode(200);
        igual("46.29", obra.arbol(obra.presupuestoId).getString("totalGeneral"));

        cambiarRegla(obra, cuerpo(regla.conEmpates(RoundingMode.HALF_EVEN)))
                .then()
                .statusCode(200)
                .body("perfilRedondeo", equalTo("SOLO_PRECIO_FINAL"))
                .body("reglaRedondeo.empates", equalTo("HALF_EVEN"));

        igual("15.42", leer(obra, "/api/v1/apus/" + apu).getString("precioUnitario"));
        igual("46.26", obra.arbol(obra.presupuestoId).getString("totalGeneral"));
    }

    @Test
    void la_base_rechaza_decimales_y_modos_fuera_del_catalogo() {
        ObraApi obra = nueva("p48-check@ex.com");
        for (String cambio : List.of(
                "redondeo_costo_fila = 1",
                "redondeo_renglon = 6",
                "redondeo_precio_unitario = NULL",
                "redondeo_empates = 'DOWN'")) {
            String sql = "UPDATE parametros_proyecto SET " + cambio
                    + " WHERE proyecto_id = (SELECT id FROM proyecto WHERE public_id = '" + obra.proyectoId + "')";
            assertThrows(
                    Exception.class,
                    () -> QuarkusTransaction.requiringNew()
                            .run(() -> em.createNativeQuery(sql).executeUpdate()),
                    cambio);
        }
    }

    /** N = 50. HM propia 1.6189 % → 0.80945 → 0.81; HM propia 0 → 0, no el 5 % del proyecto. */
    @Test
    void la_herramienta_menor_propia_admite_cero_y_6_decimales() {
        ObraApi obra = nueva("p48-hm@ex.com");
        String apu = obra.apu("A1");
        obra.fila(apu, "MANO_OBRA", obra.insumo("MO-1", "MANO_OBRA", "50"), "1", "1");
        String ruta = "/api/v1/apus/" + apu;
        igual("52.50", leer(obra, ruta).getString("costoDirecto"));

        obra.req()
                .body("0.016189")
                .patch(ruta + "/porcentaje-herramienta-menor")
                .then()
                .statusCode(200);
        igual("0.016189", leer(obra, ruta).getString("porcentajeHerramientaMenor"));
        igual("50.81", leer(obra, ruta).getString("costoDirecto"));

        obra.req()
                .body("0")
                .patch(ruta + "/porcentaje-herramienta-menor")
                .then()
                .statusCode(200);
        igual("0", leer(obra, ruta).getString("porcentajeHerramientaMenor"));
        igual("50", leer(obra, ruta).getString("costoDirecto"));
    }

    @Test
    void un_capitulo_admite_renglones_y_subcapitulos_a_la_vez() {
        ObraApi obra = nueva("p48-mixto@ex.com");
        String insumo = obra.insumo("MT-1", "MATERIAL", "10");
        String padre = obra.capitulo("Obra");
        for (String codigo : List.of("A1", "A2")) obra.fila(obra.apu(codigo), "MATERIAL", insumo, "1", null);
        List<String> apus = leer(obra, "/api/v1/presupuestos/" + obra.presupuestoId + "/apus")
                .getList("items.id");
        obra.rubro(padre, apus.get(0), "2");
        String hijo = obra.req()
                .body(Map.of("descripcion", "Parte", "parentId", padre))
                .post("/api/v1/presupuestos/" + obra.presupuestoId + "/capitulos")
                .then()
                .statusCode(201)
                .extract()
                .path("capitulos[0].subcapitulos[0].id");
        obra.rubro(hijo, apus.get(1), "3");

        JsonPath arbol = obra.arbol(obra.presupuestoId);
        assertEquals(1, arbol.getList("capitulos[0].rubros").size());
        assertEquals(1, arbol.getList("capitulos[0].subcapitulos[0].rubros").size());
        igual("30", arbol.getString("capitulos[0].subcapitulos[0].total"));
        igual("50", arbol.getString("capitulos[0].total"));
        // El renglón se numera después del subcapítulo (plan 049).
        assertEquals("1.2", arbol.getString("capitulos[0].rubros[0].item"));
        assertEquals("1.1", arbol.getString("capitulos[0].subcapitulos[0].item"));
    }

    // ------------------------------------------------------------------ apoyo

    private ObraApi nueva(String email) {
        return conCincoPorCiento(ObraApi.nueva(mailbox, email));
    }

    /** Fija la herramienta menor: el valor inicial sale de los parámetros del sistema, que otras pruebas cambian. */
    private static ObraApi conCincoPorCiento(ObraApi obra) {
        obra.cambiarHerramientaMenor("0.0500").then().statusCode(200);
        return obra;
    }

    private void comprobar(
            ObraApi obra,
            String copia,
            String apu,
            long usuario,
            String cd,
            String ct,
            String pu,
            String total,
            int decimales) {
        JsonPath detalle = leer(obra, "/api/v1/apus/" + apu);
        igual(cd, detalle.getString("costoDirecto"));
        igual(ct, detalle.getString("costoTotal"));
        igual(pu, detalle.getString("precioUnitario"));
        igual(pu, leer(obra, "/api/v1/apus/" + apu + "/calculo").getString("resumen.pu"));
        igual(
                pu,
                leer(obra, "/api/v1/presupuestos/" + obra.presupuestoId + "/apus")
                        .getString("items[0].precioUnitario"));

        for (String version : new String[] {obra.presupuestoId, copia}) {
            JsonPath arbol = obra.arbol(version);
            igual(pu, arbol.getString("capitulos[0].rubros[0].precioUnitario"));
            igual(total, arbol.getString("capitulos[0].rubros[0].precioTotal"));
            igual(total, arbol.getString("totalGeneral"));
            String apuDeVersion = arbol.getString("capitulos[0].rubros[0].apuId");
            igual(pu, leer(obra, "/api/v1/apus/" + apuDeVersion).getString("precioUnitario"));

            JsonPath resumen = leer(obra, "/api/v1/presupuestos/" + version + "/resumen");
            BigDecimal suma = new BigDecimal(resumen.getString("costoIndirecto"));
            for (Object parte : resumen.getMap("porComponente").values())
                suma = suma.add(new BigDecimal((String) parte));
            igual(total, suma.toPlainString());

            UUID id = UUID.fromString(version);
            var opciones = new OpcionesDocumento("pdf", Map.of());
            var contrato = DocumentoContratoMapper.proyectar(
                            captura.capturar(id, usuario, "apus", opciones), "apus", opciones)
                    .snapshot();
            assertEquals(decimales, contrato.parametros().redondeo().precioUnitario());
            igual(pu, contrato.apuRender().getFirst().pie().valorOfertado().toPlainString());
            igual(
                    pu,
                    contrato.capitulos()
                            .getFirst()
                            .rubros()
                            .getFirst()
                            .precioUnitario()
                            .toPlainString());

            var hoja = capturaCronograma
                    .capture(id, usuario, FormatoExportacion.XLSX, null)
                    .projection()
                    .sheet();
            igual(pu, hoja.rows().getFirst().unitPrice());
            assertEquals(decimales, hoja.unitPricePrecision());
            assertEquals(2, hoja.moneyPrecision());
            // Los períodos cierran con el total impreso, a 2 decimales.
            BigDecimal acumulado =
                    new BigDecimal(hoja.totals().accumulatedAmount().getLast());
            assertTrue(acumulado.subtract(new BigDecimal(total)).abs().compareTo(new BigDecimal("0.005")) <= 0);
        }
    }

    private static String obraDeEjemplo(ObraApi obra) {
        String apu = obra.apu("A1");
        obra.fila(apu, "MANO_OBRA", obra.insumo("MO-1", "MANO_OBRA", "5.28"), "0.9986", "1");
        obra.fila(apu, "MATERIAL", obra.insumo("MT-1", "MATERIAL", "5.61"), "2.412", null);
        obra.rubro(obra.capitulo("Obra"), apu, "10.5");
        cambiarCi(obra, CI, false).then().statusCode(200);
        return apu;
    }

    private static Response cambiarCi(ObraApi obra, String porcentaje, boolean individual) {
        return obra.req()
                .body(Map.of(
                        "porcentajeIndirecto", porcentaje,
                        "ciIndividualHabilitado", individual,
                        "politicaOverrides", "PRESERVAR"))
                .put("/api/v1/proyectos/" + obra.proyectoId + "/ci");
    }

    private static JsonPath parametros(ObraApi obra) {
        return leer(obra, "/api/v1/proyectos/" + obra.proyectoId + "/parametros");
    }

    /** Los importes del APU viajan como números: leerlos como float perdería el sexto decimal. */
    private static JsonPath leer(ObraApi obra, String ruta) {
        String cuerpo = obra.req().get(ruta).then().statusCode(200).extract().asString();
        return new JsonPath(cuerpo).using(new JsonPathConfig(JsonPathConfig.NumberReturnType.BIG_DECIMAL));
    }

    private static Response cambiarRegla(ObraApi obra, Map<String, Object> regla) {
        Map<String, Object> cuerpo = new LinkedHashMap<>();
        cuerpo.put("porcentajeHerramientaMenor", "0.0500");
        cuerpo.put("porcentajeIndirecto", parametros(obra).get("porcentajeIndirecto"));
        cuerpo.put("iva", "0.1500");
        cuerpo.put("moneda", "USD");
        cuerpo.put("reglaRedondeo", regla);
        return obra.req().body(cuerpo).put("/api/v1/proyectos/" + obra.proyectoId + "/parametros");
    }

    private static void rechaza(ObraApi obra, String punto, Object valor, String mensaje) {
        Map<String, Object> regla = cuerpo(PerfilRedondeo.CADA_COSTO_A_2.regla());
        regla.put(punto, valor);
        cambiarRegla(obra, regla)
                .then()
                .statusCode(400)
                .body("codigo", equalTo("validacion"))
                .body("mensaje", containsString(mensaje));
    }

    private static Map<String, Object> cuerpo(ReglaRedondeo r) {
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

    private static void igual(String esperado, String actual) {
        assertEquals(0, new BigDecimal(esperado).compareTo(new BigDecimal(actual)), () -> esperado + " != " + actual);
    }
}
