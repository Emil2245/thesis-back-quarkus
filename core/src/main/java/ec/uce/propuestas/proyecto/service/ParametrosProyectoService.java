package ec.uce.propuestas.proyecto.service;

import ec.uce.propuestas.common.PorcentajeConverter;
import ec.uce.propuestas.common.ProblemaException;
import ec.uce.propuestas.motor.ReglaRedondeo;
import ec.uce.propuestas.proyecto.dto.ParametrosProyectoEditarRequest;
import ec.uce.propuestas.proyecto.dto.ParametrosProyectoResponse;
import ec.uce.propuestas.proyecto.dto.ParametrosSistemaEditarRequest;
import ec.uce.propuestas.proyecto.entity.ParametrosProyecto;
import ec.uce.propuestas.proyecto.entity.ParametrosSistema;
import ec.uce.propuestas.proyecto.entity.Proyecto;
import ec.uce.propuestas.proyecto.mapper.ParametrosProyectoMapper;
import ec.uce.propuestas.proyecto.repository.ParametrosProyectoRepository;
import ec.uce.propuestas.proyecto.repository.ParametrosSistemaRepository;
import ec.uce.propuestas.usuario.audit.EventoLogActividad;
import ec.uce.propuestas.usuario.audit.service.LogActividadService;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

@ApplicationScoped
public class ParametrosProyectoService {

    @Inject
    ParametrosProyectoRepository parametrosRepository;

    @Inject
    ParametrosSistemaRepository sistemaRepository;

    @Inject
    ProyectoService proyectoService;

    @Inject
    LogActividadService logActividadService;

    /** Plan 07 — el caller llega con el {@code publicId} UUIDv7 del proyecto. */
    @Transactional
    public ParametrosProyectoResponse leer(Long usuarioId, UUID proyectoPublicId) {
        Proyecto proyecto = proyectoService.validarPropietario(usuarioId, proyectoPublicId);
        ParametrosProyecto p = obtenerOCrear(proyecto.id);
        return ParametrosProyectoMapper.toResponse(p, proyecto);
    }

    @Transactional
    public ParametrosProyectoCambio actualizar(
            Long usuarioId, UUID proyectoPublicId, ParametrosProyectoEditarRequest req) {
        Proyecto proyecto = proyectoService.validarPropietario(usuarioId, proyectoPublicId);
        ParametrosSistema sistema = leerSistema();
        PorcentajeConverter.validarDecimales(req.porcentajeHerramientaMenor(), "porcentajeHerramientaMenor");
        validarRangoDinamico(
                req.porcentajeHerramientaMenor(), sistema.rangoHmMin, sistema.rangoHmMax, "porcentajeHerramientaMenor");
        validarRangoIndirecto(req.porcentajeIndirecto());
        validarRangoDinamico(req.iva(), sistema.rangoIvaMin, sistema.rangoIvaMax, "iva");

        ParametrosProyecto p = obtenerOCrear(proyecto.id);
        // Snapshot numérico previo: escala-insensible (compareTo) y null-safe.
        BigDecimal hmPrevio = p.porcentajeHerramientaMenor;
        BigDecimal ciPrevio = p.porcentajeIndirecto;
        p.porcentajeHerramientaMenor = req.porcentajeHerramientaMenor();
        p.porcentajeIndirecto = req.porcentajeIndirecto();
        p.iva = req.iva();
        p.moneda = req.moneda();
        if (req.mostrarSeccionesVacias() != null) p.mostrarSeccionesVacias = req.mostrarSeccionesVacias();
        if (req.sufijosSeccionActivos() != null) p.sufijosSeccionActivos = req.sufijosSeccionActivos();
        if (req.mostrarSubtotalesSeccion() != null) p.mostrarSubtotalesSeccion = req.mostrarSubtotalesSeccion();
        if (req.mostrarSubtotalesPie() != null) p.mostrarSubtotalesPie = req.mostrarSubtotalesPie();
        if (req.mostrarNombreProyectoHeader() != null) {
            p.mostrarNombreProyectoHeader = req.mostrarNombreProyectoHeader();
        }
        if (req.enumerarApus() != null) p.enumerarApus = req.enumerarApus();
        if (req.mensajeFooter() != null) p.mensajeFooter = req.mensajeFooter();
        if (req.modoCodigoRubro() != null) p.modoCodigoRubro = req.modoCodigoRubro();
        ReglaRedondeo reglaPrevia = p.reglaRedondeo();
        if (req.reglaRedondeo() != null) {
            p.aplicarReglaRedondeo(req.reglaRedondeo().aRegla());
        }
        parametrosRepository.persist(p);
        return new ParametrosProyectoCambio(
                proyecto.publicId,
                cambioNumerico(ciPrevio, p.porcentajeIndirecto),
                cambioNumerico(hmPrevio, p.porcentajeHerramientaMenor),
                !reglaPrevia.equals(p.reglaRedondeo()),
                ParametrosProyectoMapper.toResponse(p, proyecto));
    }

    /**
     * Legacy parameter endpoint: keeps HM/IVA/currency writable while routing every CI
     * change through the dedicated endpoint, which requires override policy and recalculation.
     */
    @Transactional
    public ParametrosProyectoCambio actualizarParametrosLegado(
            Long usuarioId, UUID proyectoPublicId, ParametrosProyectoEditarRequest req) {
        Proyecto proyecto = proyectoService.validarPropietario(usuarioId, proyectoPublicId);
        boolean borrado = parametrosRepository
                .getEntityManager()
                .createNativeQuery("select id from proyecto where id = ?1 for update")
                .setParameter(1, proyecto.id)
                .getResultList()
                .isEmpty();
        if (borrado) throw ProblemaException.noEncontrado("Proyecto no encontrado");
        ParametrosProyecto actuales = obtenerOCrear(proyecto.id);
        if (cambioNumerico(actuales.porcentajeIndirecto, req.porcentajeIndirecto())) {
            throw ProblemaException.validacion(
                    "porcentajeIndirecto debe actualizarse mediante PUT /api/v1/proyectos/" + proyectoPublicId + "/ci");
        }
        return actualizar(usuarioId, proyectoPublicId, req);
    }

    /** True si {@code solicitado} difiere numéricamente de {@code previo}. Null-safe. */
    private static boolean cambioNumerico(BigDecimal previo, BigDecimal solicitado) {
        if (previo == null && solicitado == null) return false;
        if (previo == null || solicitado == null) return true;
        return previo.compareTo(solicitado) != 0;
    }

    /**
     * Devuelve los parámetros efectivos sin materializar la fila lazy. Los GET de
     * cálculo/resumen usan este método para permanecer estrictamente read-only.
     */
    public ParametrosProyecto obtenerEfectivosSinCrear(Long proyectoId) {
        ParametrosProyecto existentes = parametrosRepository.findById(proyectoId);
        if (existentes != null) {
            return existentes;
        }
        ParametrosProyecto defaults = new ParametrosProyecto();
        defaults.proyectoId = proyectoId;
        return defaults;
    }

    /** Crea la fila de parámetros con defaults si aún no existe (tabla de uno-a-uno). */
    @Transactional
    public ParametrosProyecto obtenerOCrear(Long proyectoId) {
        ParametrosProyecto p = parametrosRepository.findById(proyectoId);
        if (p == null) {
            p = new ParametrosProyecto();
            p.proyectoId = proyectoId;
            parametrosRepository.persist(p);
        }
        return p;
    }

    /** Parámetros globales — lectura pública. */
    public ParametrosSistema leerSistema() {
        ParametrosSistema s = sistemaRepository.findById((short) 1);
        if (s == null) throw ProblemaException.noEncontrado("Parámetros de sistema no inicializados");
        return s;
    }

    /** Mutación restringida a SUPER_ADMIN de los parámetros globales, incluidos los rangos configurables. */
    @Transactional
    public ParametrosSistema actualizarSistema(Long usuarioId, ParametrosSistemaEditarRequest req) {
        validarParesDeRangos(req);
        PorcentajeConverter.validarDecimales(req.porcentajeHerramientaMenor(), "porcentajeHerramientaMenor");
        PorcentajeConverter.validarDecimales(req.porcentajeIndirecto(), "porcentajeIndirecto");
        ParametrosSistema s = sistemaRepository.lockSingleton();
        if (s == null) throw ProblemaException.noEncontrado("Parámetros de sistema no inicializados");

        String monedaNueva = req.moneda() == null || req.moneda().isBlank() ? s.moneda : req.moneda();
        List<String> camposModificados = camposModificadosDe(s, req, monedaNueva);
        if (camposModificados.isEmpty()) {
            return s;
        }

        s.porcentajeHerramientaMenor = req.porcentajeHerramientaMenor();
        s.porcentajeIndirecto = req.porcentajeIndirecto();
        s.iva = req.iva();
        s.rangoHmMin = req.rangoHmMin();
        s.rangoHmMax = req.rangoHmMax();
        s.rangoCiMin = req.rangoCiMin();
        s.rangoCiMax = req.rangoCiMax();
        s.rangoDescuentoMin = req.rangoDescuentoMin();
        s.rangoDescuentoMax = req.rangoDescuentoMax();
        s.rangoIvaMin = req.rangoIvaMin();
        s.rangoIvaMax = req.rangoIvaMax();
        s.moneda = monedaNueva;
        s.updatedAt = Instant.now();
        logActividadService.emitir(
                usuarioId,
                EventoLogActividad.ADMIN_PARAMETROS_EDITADOS,
                "parametros_sistema",
                null,
                Map.of("operacion", "defaults.update", "camposModificados", camposModificados));
        return s;
    }

    private static List<String> camposModificadosDe(
            ParametrosSistema s, ParametrosSistemaEditarRequest req, String monedaNueva) {
        List<String> campos = new ArrayList<>();
        agregarCambio(
                campos, "porcentajeHerramientaMenor", s.porcentajeHerramientaMenor, req.porcentajeHerramientaMenor());
        agregarCambio(campos, "porcentajeIndirecto", s.porcentajeIndirecto, req.porcentajeIndirecto());
        agregarCambio(campos, "iva", s.iva, req.iva());
        agregarCambio(campos, "rangoHmMin", s.rangoHmMin, req.rangoHmMin());
        agregarCambio(campos, "rangoHmMax", s.rangoHmMax, req.rangoHmMax());
        agregarCambio(campos, "rangoCiMin", s.rangoCiMin, req.rangoCiMin());
        agregarCambio(campos, "rangoCiMax", s.rangoCiMax, req.rangoCiMax());
        agregarCambio(campos, "rangoDescuentoMin", s.rangoDescuentoMin, req.rangoDescuentoMin());
        agregarCambio(campos, "rangoDescuentoMax", s.rangoDescuentoMax, req.rangoDescuentoMax());
        agregarCambio(campos, "rangoIvaMin", s.rangoIvaMin, req.rangoIvaMin());
        agregarCambio(campos, "rangoIvaMax", s.rangoIvaMax, req.rangoIvaMax());
        if (!Objects.equals(s.moneda, monedaNueva)) campos.add("moneda");
        return List.copyOf(campos);
    }

    private static void agregarCambio(List<String> campos, String nombre, BigDecimal previo, BigDecimal nuevo) {
        if (cambioNumerico(previo, nuevo)) campos.add(nombre);
    }

    private static void validarParesDeRangos(ParametrosSistemaEditarRequest req) {
        validarMinNoMayorQueMax(req.rangoHmMin(), req.rangoHmMax(), "rangoHm");
        validarMinNoMayorQueMax(req.rangoCiMin(), req.rangoCiMax(), "rangoCi");
        validarMinNoMayorQueMax(req.rangoDescuentoMin(), req.rangoDescuentoMax(), "rangoDescuento");
        validarMinNoMayorQueMax(req.rangoIvaMin(), req.rangoIvaMax(), "rangoIva");
    }

    private static void validarMinNoMayorQueMax(BigDecimal min, BigDecimal max, String campo) {
        if (min == null || max == null) {
            throw ProblemaException.validacion("Rango " + campo + " incompleto");
        }
        if (min.compareTo(max) > 0) {
            throw ProblemaException.validacion("Rango " + campo + ": min no puede ser mayor que max");
        }
    }

    /** Mismo rango para el % del proyecto y para el propio de un APU. */
    public void validarRangoHerramientaMenor(BigDecimal valor) {
        PorcentajeConverter.validarDecimales(valor, "porcentajeHerramientaMenor");
        ParametrosSistema sistema = leerSistema();
        validarRangoDinamico(valor, sistema.rangoHmMin, sistema.rangoHmMax, "porcentajeHerramientaMenor");
    }

    /** Mismo rango para el % del proyecto y para el propio de un APU. {@code null} hereda y siempre vale. */
    public void validarRangoIndirecto(BigDecimal valor) {
        PorcentajeConverter.validarDecimales(valor, "porcentajeIndirecto");
        ParametrosSistema sistema = leerSistema();
        validarRangoDinamico(valor, sistema.rangoCiMin, sistema.rangoCiMax, "porcentajeIndirecto");
    }

    private static void validarRangoDinamico(BigDecimal valor, BigDecimal min, BigDecimal max, String campo) {
        if (valor == null) return;
        if (min != null && valor.compareTo(min) < 0) {
            throw ProblemaException.validacion(campo + " está por debajo del mínimo permitido (" + min + ")");
        }
        if (max != null && valor.compareTo(max) > 0) {
            throw ProblemaException.validacion(campo + " supera el máximo permitido (" + max + ")");
        }
    }
}
