package ec.uce.propuestas.cronograma;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

import ec.uce.propuestas.recalculo.RecalculoPendiente;
import ec.uce.propuestas.support.ColaDeBloqueos;
import ec.uce.propuestas.support.ObraApi;
import ec.uce.propuestas.usuario.auth.RecordingEnviadorCorreo;
import io.quarkus.test.junit.QuarkusTest;
import io.restassured.path.json.JsonPath;
import io.restassured.response.Response;
import jakarta.inject.Inject;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.Statement;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.Function;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInfo;

/**
 * Plan 053 — el recálculo no pisa el reparto del cronograma que otra petición guarda a la vez, y todas las
 * rutas bloquean en el mismo orden: proyecto, presupuestos por id y, al final, cronograma.
 */
@QuarkusTest
class EdicionSimultaneaCronogramaIT {

    @Inject
    RecordingEnviadorCorreo mailbox;

    @Inject
    DataSource ds;

    @Inject
    RecalculoPendiente recalculoPendiente;

    private ObraApi obra;
    private String insumo;
    private String apuManoObra;
    private String apuMaterial;
    private String capitulo;
    private String cronograma;
    private String actividad;

    /** Dos rubros de peso parecido: uno de mano de obra y otro de material. Se edita la actividad del primero. */
    @BeforeEach
    void armarObra(TestInfo prueba) {
        obra = ObraApi.nueva(
                mailbox,
                "p053-" + prueba.getTestMethod().orElseThrow().getName().hashCode() + "@ex.com");
        insumo = obra.insumo("MO-1", "MANO_OBRA", "10");
        String material = obra.insumo("MA-1", "MATERIAL", "10");
        capitulo = obra.capitulo("Obra");
        apuManoObra = obra.apu("A1");
        obra.fila(apuManoObra, "MANO_OBRA", insumo, "10", "1");
        obra.rubro(capitulo, apuManoObra, "100");
        apuMaterial = obra.apu("A2");
        obra.fila(apuMaterial, "MATERIAL", material, "10", null);
        obra.rubro(capitulo, apuMaterial, "100");
        cronograma = obra.cronograma(4);
        actividad = leerCronograma(obra.presupuestoId).getString("actividades[0].id");
    }

    @Test
    void editar_una_fila_de_apu_conserva_el_reparto() throws Exception {
        String fila = obra.leer("/api/v1/apus/" + apuManoObra)
                .getString("secciones.find { it.tipo == 'MANO_OBRA' }.detalles[0].id");
        conservaElReparto(() ->
                obra.req().body(Map.of("cantidad", "20")).patch("/api/v1/apus/" + apuManoObra + "/detalles/" + fila));
    }

    @Test
    void cambiar_un_insumo_conserva_el_reparto() throws Exception {
        conservaElReparto(() -> obra.cambiarPrecio(insumo, "20"));
    }

    @Test
    void cambiar_los_indirectos_del_proyecto_conserva_el_reparto() throws Exception {
        assertEquals(200, indirectos("0.1000").statusCode());
        // Con un indirecto propio en el otro APU, cambiar el del proyecto mueve los pesos.
        assertEquals(
                200,
                obra.req()
                        .body("0.1000")
                        .patch("/api/v1/apus/" + apuMaterial + "/porcentaje-indirecto")
                        .statusCode());
        conservaElReparto(() -> indirectos("0.3000"));
    }

    @Test
    void cambiar_la_herramienta_menor_del_proyecto_conserva_el_reparto() throws Exception {
        conservaElReparto(() -> obra.cambiarHerramientaMenor("0.2000"));
    }

    /** Al revés: si el recálculo va primero, la edición del cronograma parte de los pesos nuevos. */
    @Test
    void la_edicion_que_espera_al_recalculo_usa_el_peso_nuevo() throws Exception {
        BigDecimal pesoAntes = peso(leerCronograma(obra.presupuestoId));
        try (ColaDeBloqueos cola = ColaDeBloqueos.retener(ds, "presupuesto", obra.presupuestoId)) {
            cola.encolar(() -> obra.cambiarPrecio(insumo, "20"));
            cola.encolar(this::repartirEnElPrimerPeriodo);
            exito(cola.soltar());
        }
        assertRepartoEnElPrimerPeriodo(pesoAntes);
    }

    /** La copia espera a la edición que ya tenía la versión y se la lleva completa. */
    @Test
    void copiar_una_version_espera_a_quien_la_esta_editando() throws Exception {
        String copia;
        try (ColaDeBloqueos cola = ColaDeBloqueos.retener(ds, "presupuesto", obra.presupuestoId)) {
            cola.encolar(this::repartirEnElPrimerPeriodo);
            cola.encolar(() -> obra.req()
                    .body(Map.of("origenId", obra.presupuestoId))
                    .post("/api/v1/proyectos/" + obra.proyectoId + "/presupuestos"));
            List<Response> respuestas = cola.soltar();
            exito(respuestas);
            copia = respuestas.get(1).jsonPath().getString("presupuestoId");
        }
        JsonPath leido = leerCronograma(copia);
        assertEquals(Set.of("1"), reparto(leido).keySet(), "la copia salió sin la edición");
        assertEquals(reparto(leerCronograma(obra.presupuestoId)), reparto(leido));
    }

    /** Las versiones se bloquean por id aunque sus APU se hayan creado en otro orden. */
    @Test
    void un_recalculo_de_varias_versiones_las_bloquea_por_id() throws Exception {
        String copia = obra.duplicarVersion();
        // La primera versión se queda solo con APU más nuevos que los de la copia.
        for (String rubro : obra.arbol(obra.presupuestoId).getList("capitulos[0].rubros.id", String.class)) {
            exito(List.of(obra.req()
                    .delete("/api/v1/presupuestos/" + obra.presupuestoId + "/capitulos/" + capitulo + "/rubros/"
                            + rubro)));
        }
        for (String apu : List.of(apuManoObra, apuMaterial)) {
            exito(List.of(obra.req().delete("/api/v1/apus/" + apu)));
        }
        String nuevo = obra.apu("A3");
        obra.fila(nuevo, "MANO_OBRA", insumo, "10", "1");
        obra.rubro(capitulo, nuevo, "100");

        List<Callable<Response>> recalculos =
                List.of(() -> obra.cambiarPrecio(insumo, "20"), () -> obra.cambiarHerramientaMenor("0.2000"));
        for (Callable<Response> recalculo : recalculos) {
            try (ColaDeBloqueos cola = ColaDeBloqueos.retener(ds, "presupuesto", obra.presupuestoId)) {
                cola.encolar(recalculo);
                assertFalse(cola.hayBloqueadas("presupuesto", "public_id = '" + copia + "'"));
                exito(cola.soltar());
            }
        }
    }

    /** Dos recálculos de las dos versiones y una edición del cronograma de cada una, todos a la vez. */
    @Test
    void recalculos_y_ediciones_simultaneos_de_dos_versiones_terminan_bien() throws Exception {
        String copia = obra.duplicarVersion();
        JsonPath cronogramaCopia = leerCronograma(copia);
        String idCopia = cronogramaCopia.getString("id");
        String actividadCopia = cronogramaCopia.getString("actividades[0].id");
        try (ExecutorService hilos = Executors.newFixedThreadPool(4)) {
            for (int i = 0; i < 6; i++) {
                String precio = String.valueOf(11 + i);
                String herramienta = i % 2 == 0 ? "0.2000" : "0.1000";
                CyclicBarrier salida = new CyclicBarrier(4);
                List<Callable<Response>> acciones = List.of(
                        () -> obra.cambiarPrecio(insumo, precio),
                        () -> obra.cambiarHerramientaMenor(herramienta),
                        this::repartirEnElPrimerPeriodo,
                        () -> repartir(idCopia, actividadCopia));
                List<Future<Response>> peticiones = acciones.stream()
                        .map(accion -> hilos.submit(() -> {
                            salida.await();
                            return accion.call();
                        }))
                        .toList();
                for (Future<Response> peticion : peticiones) exito(List.of(peticion.get()));
                for (String version : List.of(obra.presupuestoId, copia)) {
                    JsonPath leido = leerCronograma(version);
                    assertEquals(Set.of("1"), reparto(leido).keySet(), "ronda " + i);
                    assertEquals("COMPLETO", leido.getString("estadoDistribucion"), "ronda " + i);
                }
            }
        }
    }

    /** Borrar una versión espera al proyecto antes de tocarla; si no, se cruzaba con un recálculo. */
    @Test
    void borrar_una_version_bloquea_primero_el_proyecto() throws Exception {
        String copia = obra.duplicarVersion();
        try (ColaDeBloqueos cola = ColaDeBloqueos.retener(ds, "proyecto", obra.proyectoId)) {
            cola.encolar(() -> obra.req().delete("/api/v1/presupuestos/" + copia));
            assertFalse(cola.hayBloqueadas("presupuesto", "public_id = '" + copia + "'"));
            exito(cola.soltar());
        }
    }

    /** Borrar el proyecto espera a quien edita el cronograma antes de borrar sus actividades. */
    @Test
    void borrar_el_proyecto_bloquea_los_presupuestos_antes_que_las_actividades() throws Exception {
        try (ColaDeBloqueos cola = ColaDeBloqueos.retener(ds, "presupuesto", obra.presupuestoId)) {
            cola.encolar(() -> obra.req().delete("/api/v1/proyectos/" + obra.proyectoId));
            assertFalse(cola.hayBloqueadas("actividad", "public_id = '" + actividad + "'"));
            exito(cola.soltar());
        }
    }

    /** Copiar o activar una versión que otra petición acaba de borrar responde 404; daba 500. */
    @Test
    void copiar_o_activar_una_version_que_se_esta_borrando_da_404() throws Exception {
        List<Function<String, Response>> acciones = List.of(
                version -> obra.req()
                        .body(Map.of("origenId", version))
                        .post("/api/v1/proyectos/" + obra.proyectoId + "/presupuestos"),
                version -> obra.req().post("/api/v1/presupuestos/" + version + "/vigente"));
        for (Function<String, Response> accion : acciones) {
            String copia = obra.duplicarVersion();
            try (ColaDeBloqueos cola = ColaDeBloqueos.retener(ds, "proyecto", obra.proyectoId)) {
                cola.encolar(() -> obra.req().delete("/api/v1/presupuestos/" + copia));
                cola.encolar(() -> accion.apply(copia));
                List<Response> respuestas = cola.soltar();
                exito(respuestas.subList(0, 1));
                assertEquals(
                        404, respuestas.get(1).statusCode(), respuestas.get(1).asString());
                assertEquals("no-encontrado", respuestas.get(1).jsonPath().getString("codigo"));
            }
        }
    }

    /** El recálculo pendiente retenía su fila mientras esperaba al proyecto, y el borrado, al revés. */
    @Test
    void el_recalculo_pendiente_no_se_cruza_con_el_borrado_del_proyecto() throws Exception {
        String pendiente = "proyecto_id = (SELECT id FROM proyecto WHERE public_id = '" + obra.proyectoId + "')";
        try (Connection con = ds.getConnection();
                Statement st = con.createStatement()) {
            st.execute("INSERT INTO recalculo_pendiente (proyecto_id) SELECT id FROM proyecto WHERE public_id = '"
                    + obra.proyectoId + "'");
        }
        String proyecto = "/api/v1/proyectos/" + obra.proyectoId;
        try (ColaDeBloqueos cola = ColaDeBloqueos.retener(ds, "proyecto", obra.proyectoId)) {
            cola.encolar(() -> obra.req().delete(proyecto));
            cola.encolar(() -> {
                recalculoPendiente.procesar();
                return obra.req().get(proyecto);
            });
            assertFalse(cola.hayBloqueadas("recalculo_pendiente", pendiente));
            List<Response> respuestas = cola.soltar();
            exito(respuestas.subList(0, 1));
            assertEquals(404, respuestas.get(1).statusCode());
        }
    }

    /** Las dos ediciones de un APU que lo leían antes de bloquear el proyecto pisaban lo que otra guardaba. */
    @Test
    void el_indirecto_y_la_especificacion_no_pisan_otra_edicion_del_apu() throws Exception {
        assertEquals(200, indirectos("0.1000").statusCode());
        String ruta = "/api/v1/apus/" + apuManoObra;
        List<Callable<Response>> ediciones = List.of(
                () -> obra.req().body("0.2000").patch(ruta + "/porcentaje-indirecto"),
                () -> obra.req().body(Map.of("especificacionTecnica", "Texto")).put(ruta + "/especificacion-tecnica"));
        for (int i = 0; i < ediciones.size(); i++) {
            String descripcion = "Descripción " + i;
            try (ColaDeBloqueos cola = ColaDeBloqueos.retener(ds, "proyecto", obra.proyectoId)) {
                cola.encolar(() ->
                        obra.req().body(Map.of("descripcion", descripcion)).patch(ruta));
                cola.encolar(ediciones.get(i));
                exito(cola.soltar());
            }
            assertEquals(descripcion, obra.leer(ruta).getString("descripcion"));
        }
    }

    /**
     * Uno cambia el precio y otro guarda el formulario sin tocarlo. Con 6 decimales, Hibernate no veía cambios:
     * el insumo quedaba con el precio nuevo y el APU con el viejo.
     */
    @Test
    void guardar_un_insumo_a_la_vez_no_deja_el_apu_con_el_precio_viejo() throws Exception {
        ejecutar("UPDATE insumo SET precio_unitario = 10.123456 WHERE public_id = '" + insumo + "'");
        try (ColaDeBloqueos cola = ColaDeBloqueos.retener(ds, "proyecto", obra.proyectoId)) {
            cola.encolar(() -> guardarInsumo(insumo, "20"));
            cola.encolar(() -> guardarInsumo(insumo, "10.123456"));
            List<Response> respuestas = cola.soltar();
            exito(respuestas.subList(0, 1));
            // Ya no es «el valor guardado», así que se le aplica el límite de 2 decimales.
            assertEquals(400, respuestas.get(1).statusCode());
        }
        assertCostoConPrecio("200");
    }

    /** Las filas del CSV que no cambian también se leen, y su insumo se usa después para recalcular los APU. */
    @Test
    void importar_un_csv_a_la_vez_no_recalcula_con_un_precio_viejo() throws Exception {
        String otro = obra.insumo("MO-2", "MANO_OBRA", "5");
        obra.fila(apuManoObra, "MANO_OBRA", otro, "1", "1");
        String csv = "codigo,tipo,descripcion,unidad,precio\nMO-1,MANO_OBRA,Insumo MO-1,h,10\n"
                + "MO-2,MANO_OBRA,Insumo MO-2,h,6\n";
        try (ColaDeBloqueos cola = ColaDeBloqueos.retener(ds, "proyecto", obra.proyectoId)) {
            cola.encolar(() -> guardarInsumo(insumo, "20"));
            cola.encolar(() -> obra.importarInsumos(csv));
            List<Response> respuestas = cola.soltar();
            exito(respuestas);
        }
        assertCostoConPrecio("100");
    }

    @Test
    void editar_un_insumo_que_se_esta_borrando_da_404() throws Exception {
        String libre = obra.insumo("MO-3", "MANO_OBRA", "5");
        try (ColaDeBloqueos cola = ColaDeBloqueos.retener(ds, "proyecto", obra.proyectoId)) {
            cola.encolar(() -> obra.req().delete("/api/v1/proyectos/" + obra.proyectoId + "/insumos/" + libre));
            cola.encolar(() -> guardarInsumo(libre, "6"));
            List<Response> respuestas = cola.soltar();
            exito(respuestas.subList(0, 1));
            assertEquals(404, respuestas.get(1).statusCode(), respuestas.get(1).asString());
        }
    }

    @Test
    void duplicar_un_apu_espera_a_quien_lo_esta_editando() throws Exception {
        try (ColaDeBloqueos cola = ColaDeBloqueos.retener(ds, "proyecto", obra.proyectoId)) {
            cola.encolar(() -> obra.req().body(Map.of("descripcion", "Nueva")).patch("/api/v1/apus/" + apuManoObra));
            cola.encolar(() -> obra.req().body(Map.of()).post("/api/v1/apus/" + apuManoObra + "/duplicar"));
            List<Response> respuestas = cola.soltar();
            exito(respuestas);
            assertEquals("Nueva", respuestas.get(1).jsonPath().getString("descripcion"));
        }
    }

    @Test
    void cambiar_datos_de_un_proyecto_que_se_esta_borrando_da_404() throws Exception {
        List<Callable<Response>> ediciones = List.of(
                () -> guardarInsumo(insumo, "20"),
                () -> obra.cambiarHerramientaMenor("0.2000"),
                () -> indirectos("0.1000"));
        try (ColaDeBloqueos cola = ColaDeBloqueos.retener(ds, "proyecto", obra.proyectoId)) {
            cola.encolar(() -> obra.req().delete("/api/v1/proyectos/" + obra.proyectoId));
            for (Callable<Response> edicion : ediciones) cola.encolar(edicion);
            List<Response> respuestas = cola.soltar();
            exito(respuestas.subList(0, 1));
            for (Response r : respuestas.subList(1, 4)) assertEquals(404, r.statusCode(), r.asString());
        }
    }

    private Response guardarInsumo(String id, String precio) {
        String codigo = id.equals(insumo) ? "MO-1" : "MO-3";
        return obra.req()
                .body(Map.of("descripcion", "Insumo " + codigo, "unidad", "h", "precioUnitario", precio))
                .put("/api/v1/proyectos/" + obra.proyectoId + "/insumos/" + id);
    }

    /** Costo de la fila de 10 horas del primer insumo; debe salir del precio que quedó guardado. */
    private void assertCostoConPrecio(String costo) {
        String fila = "secciones.find { it.tipo == 'MANO_OBRA' }.detalles[0].";
        JsonPath apu = obra.leer("/api/v1/apus/" + apuManoObra);
        BigDecimal segunElPrecio = new BigDecimal(apu.getString(fila + "precioEfectivo")).multiply(BigDecimal.TEN);
        BigDecimal guardado = new BigDecimal(apu.getString(fila + "costo"));
        assertEquals(0, segunElPrecio.compareTo(guardado), "costo " + guardado + " y debía ser " + segunElPrecio);
        assertEquals(0, new BigDecimal(costo).compareTo(guardado), "costo " + guardado);
    }

    private void ejecutar(String sql) throws Exception {
        try (Connection con = ds.getConnection();
                Statement st = con.createStatement()) {
            assertEquals(1, st.executeUpdate(sql));
        }
    }

    /** La edición del cronograma se guarda primero; el recálculo ya había empezado y va detrás. */
    private void conservaElReparto(Callable<Response> recalculo) throws Exception {
        BigDecimal pesoAntes = peso(leerCronograma(obra.presupuestoId));
        try (ColaDeBloqueos cola = ColaDeBloqueos.retener(ds, "presupuesto", obra.presupuestoId)) {
            cola.encolar(this::repartirEnElPrimerPeriodo);
            cola.encolar(recalculo);
            exito(cola.soltar());
        }
        assertRepartoEnElPrimerPeriodo(pesoAntes);
    }

    private void assertRepartoEnElPrimerPeriodo(BigDecimal pesoAntes) {
        JsonPath leido = leerCronograma(obra.presupuestoId);
        BigDecimal pesoDespues = peso(leido);
        assertNotEquals(0, pesoAntes.compareTo(pesoDespues), "el recálculo debía cambiar el peso");
        assertEquals(Set.of("1"), reparto(leido).keySet(), "se perdió el reparto");
        assertEquals(0, new BigDecimal(reparto(leido).get("1")).compareTo(pesoDespues));
    }

    private Response repartirEnElPrimerPeriodo() {
        return repartir(cronograma, actividad);
    }

    private Response repartir(String idCronograma, String idActividad) {
        return obra.req()
                .body(Map.of("operacion", "DISTRIBUIR_UNIFORME", "periodos", List.of(1)))
                .patch("/api/v1/cronogramas/" + idCronograma + "/actividades/" + idActividad);
    }

    private Response indirectos(String porcentaje) {
        return obra.req()
                .body(Map.of(
                        "porcentajeIndirecto",
                        porcentaje,
                        "ciIndividualHabilitado",
                        true,
                        "politicaOverrides",
                        "PRESERVAR"))
                .put("/api/v1/proyectos/" + obra.proyectoId + "/ci");
    }

    private JsonPath leerCronograma(String presupuesto) {
        return obra.leer("/api/v1/presupuestos/" + presupuesto + "/cronograma");
    }

    private static BigDecimal peso(JsonPath leido) {
        return new BigDecimal(leido.getString("actividades[0].pesoPonderado"));
    }

    private static Map<String, String> reparto(JsonPath leido) {
        return leido.getMap("actividades[0].avancePorPeriodo", String.class, String.class);
    }

    private static void exito(List<Response> respuestas) {
        for (Response respuesta : respuestas) {
            assertEquals(2, respuesta.statusCode() / 100, () -> respuesta.statusCode() + " " + respuesta.asString());
        }
    }
}
