package ec.uce.propuestas.schema;

import static org.junit.jupiter.api.Assertions.assertEquals;

import ec.uce.propuestas.apu.dto.ApuCrearRequest;
import ec.uce.propuestas.apu.dto.ApuDetalleResponse;
import ec.uce.propuestas.apu.dto.ApuResponse;
import ec.uce.propuestas.apu.service.ApuCrudService;
import ec.uce.propuestas.motor.SeccionTipo;
import ec.uce.propuestas.plantilla.dto.AdvertenciaPlantillaResponse;
import ec.uce.propuestas.plantilla.dto.PlantillaApuCrearRequest;
import ec.uce.propuestas.plantilla.service.PlantillaApuService;
import ec.uce.propuestas.plantilla.service.ReferenciaInsumo;
import ec.uce.propuestas.plantilla.service.ResolverInsumoPlantillaService;
import ec.uce.propuestas.support.ProyectosSembrados;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.UUID;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;

/** Plan 053 — los casos que destaparon el fallo, con los proyectos y el catálogo sembrados. */
@QuarkusTest
class PlantillasEntreProyectosRealesIT {

    private static final String PEQUENO = ProyectosSembrados.LICO;
    private static final String GRANDE = ProyectosSembrados.RECEP;

    @Inject
    DataSource ds;

    @Inject
    PlantillaApuService plantillas;

    @Inject
    ApuCrudService apus;

    @Inject
    ResolverInsumoPlantillaService resolver;

    @Test
    void el_insumo_se_reconoce_entre_proyectos_sin_confundirlo_con_otro() throws Exception {
        ProyectosSembrados.migrar(ds);
        // Sin las bases centrales de la UPEC, que ahora tienen esos insumos: así solo cuenta lo que tiene el proyecto.
        ejecutar("UPDATE base_insumos SET archivada = true WHERE nombre LIKE '%UPEC%'");

        losQueYaTieneConOtroCodigoSeReconocen();
        elMartilloNoEsLaRetroexcavadora();
        elApuDeTulcanSinHerramientaMenorCuestaLoMismo();
        losDeTulcanSeEncuentranEnSuBaseCentral();

        ejecutar("UPDATE base_insumos SET archivada = false");
        elMartilloLlegaDeSuBaseCentral();
    }

    /** RE-CEP ya tiene, con otro código, 5 de los 26 insumos de LICO; quedaban en 0. */
    private void losQueYaTieneConOtroCodigoSeReconocen() throws Exception {
        String filasDeLico =
                "FROM apu_detalle d JOIN apu_seccion s ON s.id = d.seccion_id JOIN apu a ON a.id = s.apu_id "
                        + "JOIN presupuesto p ON p.id = a.presupuesto_id JOIN proyecto y ON y.id = p.proyecto_id "
                        + "WHERE NOT d.es_herramienta_menor AND p.es_vigente AND y.codigo = '" + PEQUENO + "'";
        Set<String> todos = new TreeSet<>();
        Map<String, String> reconocidos = new TreeMap<>();
        for (String codigo : leer("SELECT DISTINCT a.codigo " + filasDeLico)) {
            List<String> originales = leer(
                    "SELECT d.insumo_id " + filasDeLico + " AND a.codigo = '" + codigo + "' ORDER BY s.orden, d.orden");
            List<ApuDetalleResponse> copiadas =
                    filas(copiarApu(PEQUENO, codigo, GRANDE).apu());
            for (int i = 0; i < originales.size(); i++) {
                todos.add(originales.get(i));
                if (copiadas.get(i).insumoId() != null) {
                    reconocidos.put(originales.get(i), copiadas.get(i).descripcion());
                }
            }
        }
        assertEquals(26, todos.size());
        assertEquals(5, reconocidos.size(), "" + reconocidos);
    }

    /** El APU 1 de LICO vale 5.22; cargado en RE-CEP salía a 15.29, con retroexcavadora y sin aviso. */
    private void elMartilloNoEsLaRetroexcavadora() throws Exception {
        var creado = copiarApu(PEQUENO, "1", GRANDE);

        assertEquals(
                List.of("codigo-de-otro-insumo"),
                creado.advertencias().stream()
                        .map(AdvertenciaPlantillaResponse::motivo)
                        .distinct()
                        .toList());
        List<ApuDetalleResponse> filas = filas(creado.apu());
        assertEquals(List.of(), filas.stream().filter(f -> f.insumoId() != null).toList());
        assertEquals(
                descripcionesOriginales(PEQUENO, "1"),
                filas.stream().map(ApuDetalleResponse::descripcion).sorted().toList());
        assertEquals(0, creado.apu().costoDirecto().signum());
        // El proyecto de destino no recibe insumos nuevos.
        assertEquals(
                "611",
                uno("SELECT count(*) FROM insumo i JOIN base_insumos b ON b.id = i.base_id "
                        + "JOIN proyecto y ON y.id = b.proyecto_id WHERE y.codigo = '" + GRANDE + "'"));

        // En su propio proyecto sigue saliendo igual que el original.
        var propio = copiarApu(PEQUENO, "1", PEQUENO);
        assertEquals(List.of(), propio.advertencias());
        assertEquals(
                0,
                new BigDecimal(uno("SELECT a.costo_directo FROM apu a JOIN presupuesto p ON p.id = a.presupuesto_id "
                                + "JOIN proyecto y ON y.id = p.proyecto_id WHERE a.codigo = '1' AND p.es_vigente "
                                + "AND y.codigo = '" + PEQUENO + "'"))
                        .compareTo(propio.apu().costoDirecto()));
    }

    /** 503AV3 no tiene fila de herramienta menor: vale 7.92 y la plantilla lo dejaba en 8.07. */
    private void elApuDeTulcanSinHerramientaMenorCuestaLoMismo() throws Exception {
        String tulcan = ProyectosSembrados.TULCAN;
        ApuResponse copia = copiarApu(tulcan, "503AV3", tulcan).apu();
        assertEquals(0, new BigDecimal("7.92").compareTo(copia.costoDirecto()), "" + copia.costoDirecto());
    }

    /** Con su base central, la misma plantilla trae el martillo con el código derivado, porque el suyo es de otro. */
    private void elMartilloLlegaDeSuBaseCentral() throws Exception {
        var creado = copiarApu(PEQUENO, "1", GRANDE);

        List<ApuDetalleResponse> filas = filas(creado.apu());
        assertEquals(descripcionesOriginales(PEQUENO, "1").size(), filas.size());
        assertEquals(List.of(), filas.stream().filter(f -> f.insumoId() == null).toList());
        assertEquals(
                "4.850000",
                uno("SELECT i.precio_unitario FROM insumo i JOIN base_insumos b ON b.id = i.base_id "
                        + "JOIN proyecto y ON y.id = b.proyecto_id WHERE y.codigo = '" + GRANDE
                        + "' AND i.codigo = 'EQ-0001 (2)' AND i.descripcion = 'Martillo neumático'"));
    }

    /** Cada insumo del ejemplo de Tulcán está en su base central: en un proyecto vacío ninguno se pierde. */
    private void losDeTulcanSeEncuentranEnSuBaseCentral() throws Exception {
        ejecutar("INSERT INTO proyecto (usuario_id, nombre_proyecto, anio, direccion_institucional) "
                + "SELECT usuario_id, 'Obra vacía', 2026, 'UCE' FROM proyecto "
                + "WHERE codigo = '" + ProyectosSembrados.TULCAN + "'");
        long vacio = Long.parseLong(uno("SELECT id FROM proyecto WHERE nombre_proyecto = 'Obra vacía'"));
        record DeTulcan(ReferenciaInsumo referencia, SeccionTipo tipo) {}
        List<DeTulcan> deTulcan = new ArrayList<>();
        try (Connection c = ds.getConnection();
                Statement st = c.createStatement();
                ResultSet rs = st.executeQuery("SELECT c.public_id, i.codigo, i.descripcion, i.unidad, i.tipo "
                        + "FROM insumo i JOIN insumo c ON c.id = i.insumo_central_id JOIN base_insumos b ON b.id = i.base_id JOIN proyecto y ON y.id = b.proyecto_id "
                        + "WHERE y.codigo = '" + ProyectosSembrados.TULCAN + "'")) {
            while (rs.next()) {
                deTulcan.add(new DeTulcan(
                        new ReferenciaInsumo(
                                rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3), rs.getString(4)),
                        SeccionTipo.valueOf(rs.getString(5))));
            }
        }

        Map<String, Integer> resultado = new TreeMap<>();
        QuarkusTransaction.requiringNew().timeout(120).run(() -> {
            var insumos = resolver.leerInsumos(
                    vacio, deTulcan.stream().map(i -> i.referencia()).toList());
            for (DeTulcan i : deTulcan) {
                var r = resolver.resolver(i.referencia(), i.tipo(), insumos);
                resultado.merge(
                        r.advertencias().isEmpty()
                                ? "encontrado"
                                : r.advertencias().getFirst().motivo(),
                        1,
                        Integer::sum);
            }
        });

        assertEquals(Map.of("encontrado", 621), resultado);
    }

    private ApuCrudService.ResultadoCrear copiarApu(String origen, String codigoApu, String destino) throws Exception {
        String vigente = "JOIN proyecto y ON y.id = p.proyecto_id WHERE p.es_vigente AND y.codigo = '";
        long apu = Long.parseLong(uno("SELECT a.id FROM apu a JOIN presupuesto p ON p.id = a.presupuesto_id " + vigente
                + origen + "' AND a.codigo = '" + codigoApu + "'"));
        long presupuesto = Long.parseLong(uno("SELECT p.id FROM presupuesto p " + vigente + destino + "'"));
        long usuario = Long.parseLong(uno("SELECT usuario_id FROM proyecto WHERE codigo = '" + origen + "'"));
        var plantilla = plantillas.guardarDesdeApu(apu, new PlantillaApuCrearRequest("Copia", null), usuario);
        return apus.crear(presupuesto, new ApuCrearRequest(null, "Desde plantilla", "u", plantilla.id()), usuario);
    }

    private static List<ApuDetalleResponse> filas(ApuResponse apu) {
        return apu.secciones().stream()
                .map(s -> s.detalles())
                .flatMap(Collection::stream)
                .filter(f -> !f.esHerramientaMenor())
                .toList();
    }

    private List<String> descripcionesOriginales(String proyecto, String apu) throws Exception {
        return leer("SELECT i.descripcion FROM apu_detalle d JOIN insumo i ON i.id = d.insumo_id "
                        + "JOIN apu_seccion s ON s.id = d.seccion_id JOIN apu a ON a.id = s.apu_id "
                        + "JOIN presupuesto p ON p.id = a.presupuesto_id JOIN proyecto y ON y.id = p.proyecto_id "
                        + "WHERE p.es_vigente AND a.codigo = '" + apu + "' AND y.codigo = '" + proyecto + "'")
                .stream()
                .sorted()
                .toList();
    }

    private void ejecutar(String sql) throws Exception {
        try (Connection c = ds.getConnection();
                Statement st = c.createStatement()) {
            st.execute(sql);
        }
    }

    private String uno(String sql) throws Exception {
        List<String> filas = leer(sql);
        assertEquals(1, filas.size(), sql);
        return filas.getFirst();
    }

    private List<String> leer(String sql) throws Exception {
        try (Connection c = ds.getConnection();
                Statement st = c.createStatement();
                ResultSet rs = st.executeQuery(sql)) {
            List<String> filas = new ArrayList<>();
            while (rs.next()) filas.add(rs.getString(1));
            return filas;
        }
    }
}
