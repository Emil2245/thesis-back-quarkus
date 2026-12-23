package ec.uce.propuestas.proyecto.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import ec.uce.propuestas.proyecto.dto.ParametrosProyectoEditarRequest;
import ec.uce.propuestas.proyecto.entity.EstadoProyecto;
import ec.uce.propuestas.proyecto.entity.ModoCodigoRubro;
import ec.uce.propuestas.proyecto.entity.PlazoUnidad;
import ec.uce.propuestas.proyecto.entity.Proyecto;
import ec.uce.propuestas.proyecto.repository.ProyectoRepository;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.Statement;
import java.util.UUID;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * WU-06 — Seam neutro de cambio de parámetros.
 *
 * <p>Plan 07 — verifica que {@link ParametrosProyectoService#actualizar} devuelve
 * un {@link ParametrosProyectoCambio} con el {@code publicId} UUIDv7 del proyecto
 * (identidad externa, no {@code BIGINT}) y los flags de cambio %HM / %CI basados
 * en comparación numérica (escala-insensible, null-safe). El seam es neutro: no
 * importa tipos de recálculo ni dispara eventos del framework.</p>
 */
@QuarkusTest
class ParametrosProyectoCambioTest {

    @Inject
    ParametrosProyectoService parametrosService;

    @Inject
    ProyectoRepository proyectoRepository;

    @Inject
    DataSource ds;

    @BeforeEach
    void reset() throws Exception {
        try (Connection con = ds.getConnection();
                Statement st = con.createStatement()) {
            st.execute("TRUNCATE TABLE apu_detalle, apu_seccion, apu, rubro, capitulo, presupuesto, "
                    + "insumo, base_insumos, parametros_proyecto, firmante, proyecto, "
                    + "token_usuario, refresh_token, usuario RESTART IDENTITY CASCADE");
        }
        // Relajar rangos para que las pruebas se concentren en la lógica del seam.
        try (Connection con = ds.getConnection();
                PreparedStatement ps = con.prepareStatement("UPDATE parametros_sistema SET "
                        + "rango_hm_min = 0.0000, rango_hm_max = 1.0000, "
                        + "rango_ci_min = 0.0000, rango_ci_max = 1.0000, "
                        + "rango_iva_min = 0.0000, rango_iva_max = 1.0000 WHERE id = 1")) {
            ps.executeUpdate();
        }
    }

    private Long crearUsuario() {
        return QuarkusTransaction.requiringNew().call(() -> {
            try (Connection con = ds.getConnection();
                    PreparedStatement ps = con.prepareStatement(
                            "INSERT INTO usuario (nombre, email, password_hash, rol, email_verificado, activo) "
                                    + "VALUES ('Cambio Param', 'cambio-param@ex.com', 'hash', 'USUARIO', TRUE, TRUE) RETURNING id");
                    var rs = ps.executeQuery()) {
                rs.next();
                return rs.getLong(1);
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        });
    }

    private UUID crearProyecto(Long usuarioId) {
        return QuarkusTransaction.requiringNew().call(() -> {
            Proyecto p = new Proyecto();
            p.usuarioId = usuarioId;
            p.nombreProyecto = "Cambio parametros";
            p.anio = (short) 2026;
            p.plazoEjecucion = (short) 6;
            p.plazoUnidad = PlazoUnidad.MES;
            p.estado = EstadoProyecto.BORRADOR;
            p.direccionInstitucional = "GAD";
            proyectoRepository.persist(p);
            proyectoRepository.getEntityManager().flush();
            return p.publicId;
        });
    }

    private ParametrosProyectoEditarRequest req(String hm, String ci, String iva, String moneda) {
        return new ParametrosProyectoEditarRequest(
                hm == null ? null : new BigDecimal(hm),
                ci == null ? null : new BigDecimal(ci),
                iva == null ? null : new BigDecimal(iva),
                moneda);
    }

    @Test
    void TC_WU06_primer_update_con_valores_iguales_marca_false_y_devuelve_publicId() {
        Long usuarioId = crearUsuario();
        UUID proyectoPublicId = crearProyecto(usuarioId);

        ParametrosProyectoCambio cambio =
                parametrosService.actualizar(usuarioId, proyectoPublicId, req("0.0500", "0.1800", "0.1500", "USD"));

        assertEquals(proyectoPublicId, cambio.proyectoId(), "proyectoId del seam debe ser el publicId UUIDv7");
        assertFalse(cambio.porcentajeHerramientaMenorCambio(), "%HM igual al default 0.0500 → no cambia");
        assertTrue(cambio.porcentajeIndirectoCambio(), "%CI pasa de null a 0.1800 → cambia");
        assertNotNull(cambio.parametros());
        assertEquals(
                proyectoPublicId,
                cambio.parametros().proyectoId(),
                "el response ParametrosProyectoResponse.proyectoId es el publicId UUIDv7");
        assertEquals(new BigDecimal("0.0500"), cambio.parametros().porcentajeHerramientaMenor());
        assertEquals(new BigDecimal("0.1800"), cambio.parametros().porcentajeIndirecto());
    }

    @Test
    void TC_WU06_cambio_escala_insensible_marca_false() {
        Long usuarioId = crearUsuario();
        UUID proyectoPublicId = crearProyecto(usuarioId);

        // Sembrar HM 0.0700 con CI 0.1800.
        parametrosService.actualizar(usuarioId, proyectoPublicId, req("0.0700", "0.1800", "0.1500", "USD"));

        // Reenviar HM 0.07 (otra escala) y CI 0.1800 igual → numéricamente sin cambio.
        ParametrosProyectoCambio cambio =
                parametrosService.actualizar(usuarioId, proyectoPublicId, req("0.07", "0.1800", "0.1500", "USD"));

        assertFalse(
                cambio.porcentajeHerramientaMenorCambio(),
                "0.0700 vs 0.07 son numéricamente iguales (escala-insensible)");
        assertFalse(cambio.porcentajeIndirectoCambio(), "%CI igual → no cambia");
        assertEquals(proyectoPublicId, cambio.proyectoId());
    }

    @Test
    void TC_WU06_cambio_numerico_marca_true_para_ambos_flags() {
        Long usuarioId = crearUsuario();
        UUID proyectoPublicId = crearProyecto(usuarioId);

        parametrosService.actualizar(usuarioId, proyectoPublicId, req("0.0500", "0.1800", "0.1500", "USD"));

        ParametrosProyectoCambio cambio =
                parametrosService.actualizar(usuarioId, proyectoPublicId, req("0.0700", "0.2500", "0.1500", "USD"));

        assertTrue(cambio.porcentajeHerramientaMenorCambio());
        assertTrue(cambio.porcentajeIndirectoCambio());
        assertEquals(proyectoPublicId, cambio.proyectoId());
    }

    @Test
    void TC_WU06_limpiar_ci_marca_true_porque_no_es_null_a_null() {
        Long usuarioId = crearUsuario();
        UUID proyectoPublicId = crearProyecto(usuarioId);

        // Sembrar CI con valor.
        parametrosService.actualizar(usuarioId, proyectoPublicId, req("0.0500", "0.1800", "0.1500", "USD"));

        // Pasar CI a null → cambio real (null-safe).
        ParametrosProyectoCambio cambio =
                parametrosService.actualizar(usuarioId, proyectoPublicId, req("0.0500", null, "0.1500", "USD"));

        assertTrue(cambio.porcentajeIndirectoCambio(), "0.1800 → null cuenta como cambio");
        assertFalse(cambio.porcentajeHerramientaMenorCambio(), "%HM sin tocar → no cambia");
    }

    private ParametrosProyectoEditarRequest reqPresentacion(
            Boolean nombreHeader, Boolean enumerar, String footer, ModoCodigoRubro modo) {
        return new ParametrosProyectoEditarRequest(
                new BigDecimal("0.0500"),
                new BigDecimal("0.1800"),
                new BigDecimal("0.1500"),
                "USD",
                false,
                false,
                false,
                true,
                nombreHeader,
                enumerar,
                footer,
                modo,
                null);
    }

    @Test
    void TC_P39_a_presentacion_y_codificacion_se_persisten_y_se_leen() {
        Long usuarioId = crearUsuario();
        UUID proyectoPublicId = crearProyecto(usuarioId);

        parametrosService.actualizar(
                usuarioId, proyectoPublicId, reqPresentacion(true, true, "Pie personalizado", ModoCodigoRubro.MANUAL));

        var leido = parametrosService.leer(usuarioId, proyectoPublicId);
        assertFalse(leido.mostrarSeccionesVacias());
        assertFalse(leido.sufijosSeccionActivos());
        assertFalse(leido.mostrarSubtotalesSeccion());
        assertTrue(leido.mostrarSubtotalesPie());
        assertTrue(leido.mostrarNombreProyectoHeader());
        assertTrue(leido.enumerarApus());
        assertEquals("Pie personalizado", leido.mensajeFooter());
        assertEquals(ModoCodigoRubro.MANUAL, leido.modoCodigoRubro());
    }

    @Test
    void TC_P39_b_omitir_presentacion_conserva_valores_guardados() {
        Long usuarioId = crearUsuario();
        UUID proyectoPublicId = crearProyecto(usuarioId);
        parametrosService.actualizar(
                usuarioId, proyectoPublicId, reqPresentacion(true, true, "Pie personalizado", ModoCodigoRubro.MANUAL));

        parametrosService.actualizar(usuarioId, proyectoPublicId, req("0.0600", "0.1800", "0.1500", "USD"));

        var leido = parametrosService.leer(usuarioId, proyectoPublicId);
        assertEquals(new BigDecimal("0.0600"), leido.porcentajeHerramientaMenor());
        assertTrue(leido.mostrarNombreProyectoHeader());
        assertTrue(leido.enumerarApus());
        assertTrue(leido.mostrarSubtotalesPie());
        assertFalse(leido.mostrarSeccionesVacias());
        assertEquals("Pie personalizado", leido.mensajeFooter());
        assertEquals(ModoCodigoRubro.MANUAL, leido.modoCodigoRubro());
    }

    @Test
    void TC_P39_c_modo_codigo_rubro_manual_va_y_vuelve_a_autogenerado() {
        Long usuarioId = crearUsuario();
        UUID proyectoPublicId = crearProyecto(usuarioId);

        parametrosService.actualizar(
                usuarioId, proyectoPublicId, reqPresentacion(null, null, null, ModoCodigoRubro.MANUAL));
        assertEquals(
                ModoCodigoRubro.MANUAL,
                parametrosService.leer(usuarioId, proyectoPublicId).modoCodigoRubro());

        parametrosService.actualizar(
                usuarioId, proyectoPublicId, reqPresentacion(null, null, null, ModoCodigoRubro.AUTOGENERADO));
        assertEquals(
                ModoCodigoRubro.AUTOGENERADO,
                parametrosService.leer(usuarioId, proyectoPublicId).modoCodigoRubro());
    }

    @Test
    void TC_WU06_seam_neutral_no_importa_recalculo() throws Exception {
        Path servicio = Path.of("core/src/main/java/ec/uce/propuestas/proyecto/service/ParametrosProyectoService.java");
        Path costura = Path.of("core/src/main/java/ec/uce/propuestas/proyecto/service/ParametrosProyectoCambio.java");
        assertTrue(Files.exists(servicio), "Debe existir el source del servicio");
        assertTrue(Files.exists(costura), "Debe existir el source del seam");
        String fuenteServicio = Files.readString(servicio).toLowerCase();
        String fuenteCostura = Files.readString(costura).toLowerCase();
        assertFalse(
                fuenteServicio.contains("recalculo"),
                "ParametrosProyectoService no debe importar ni invocar nada de recálculo");
        assertFalse(
                fuenteCostura.contains("recalculo"),
                "ParametrosProyectoCambio (seam neutro) no debe importar nada de recálculo");
    }
}
