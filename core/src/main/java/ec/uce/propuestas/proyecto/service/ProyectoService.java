package ec.uce.propuestas.proyecto.service;

import ec.uce.propuestas.common.ProblemaException;
import ec.uce.propuestas.common.dto.Page;
import ec.uce.propuestas.insumo.service.BaseInsumosService;
import ec.uce.propuestas.presupuesto.service.PresupuestoService;
import ec.uce.propuestas.proyecto.dto.ProyectoCrearRequest;
import ec.uce.propuestas.proyecto.dto.ProyectoEditarRequest;
import ec.uce.propuestas.proyecto.dto.ProyectoResponse;
import ec.uce.propuestas.proyecto.entity.EstadoProyecto;
import ec.uce.propuestas.proyecto.entity.PlazoUnidad;
import ec.uce.propuestas.proyecto.entity.Proyecto;
import ec.uce.propuestas.proyecto.mapper.ProyectoMapper;
import ec.uce.propuestas.proyecto.repository.ParametrosProyectoRepository;
import ec.uce.propuestas.proyecto.repository.ProyectoRepository;
import ec.uce.propuestas.usuario.audit.EventoLogActividad;
import ec.uce.propuestas.usuario.audit.service.LogActividadService;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@ApplicationScoped
public class ProyectoService {

    @Inject
    ProyectoRepository proyectoRepository;

    @Inject
    PresupuestoService presupuestoService;

    @Inject
    BaseInsumosService baseInsumosService;

    @Inject
    ParametrosProyectoRepository parametrosProyectoRepository;

    @Inject
    LogActividadService logActividadService;

    /** Lista los proyectos del usuario autenticado (propietario), paginado. */
    public Page<ProyectoResponse> listarDeUsuario(
            Long usuarioId, String q, EstadoProyecto estado, int pageIndex, int pageSize) {
        List<Proyecto> items = proyectoRepository.buscarDePropietario(usuarioId, q, estado, pageIndex, pageSize);
        long total = proyectoRepository.contarDePropietario(usuarioId, q, estado);
        return Page.of(items.stream().map(ProyectoMapper::toResponse).toList(), total, pageIndex, pageSize);
    }

    @Transactional
    public ProyectoResponse crear(Long usuarioId, ProyectoCrearRequest req) {
        Proyecto p = new Proyecto();
        p.usuarioId = usuarioId;
        p.nombreProyecto = req.nombreProyecto();
        p.codigo = req.codigo();
        p.descripcion = req.descripcion();
        p.anio = req.anio();
        p.fechaInicio = req.fechaInicio();
        p.plazoEjecucion = req.plazoEjecucion();
        p.plazoUnidad = req.plazoUnidad() == null
                ? null
                : PlazoUnidad.valueOf(req.plazoUnidad().toUpperCase());
        p.direccionInstitucional = req.direccionInstitucional();
        p.subdireccionInstitucional = req.subdireccionInstitucional();
        p.estado = EstadoProyecto.BORRADOR;
        proyectoRepository.persist(p);
        proyectoRepository.flush();
        // Plan 037 / DM §15: cada proyecto conserva una copia de los 12 defaults
        // vigentes al momento de crearse. Presupuesto v1, parámetros y base de insumos nacen en la
        // misma transacción que el proyecto; cualquier fallo revierte el agregado.
        if (parametrosProyectoRepository.crearDesdeSistema(p.id) != 1) {
            throw new IllegalStateException("No existe el singleton de parámetros del sistema");
        }
        presupuestoService.crearVigenteInicial(p.id);
        baseInsumosService.asegurarBaseProyecto(p.id);
        logActividadService.emitir(usuarioId, EventoLogActividad.PROYECTO_CREADO, "proyecto", p.publicId, Map.of());
        return ProyectoMapper.toResponse(p);
    }

    /**
     * Plan 07 — edición vía identidad externa (UUIDv7). Resuelve por
     * {@code publicId + owner} a BIGINT interno antes de mutar. Una entrada
     * ajena o inexistente lanza 404 (RNF-05).
     */
    @Transactional
    public ProyectoResponse actualizar(Long usuarioId, UUID publicId, ProyectoEditarRequest req) {
        Proyecto p = bloquear(usuarioId, publicId);
        p.nombreProyecto = req.nombreProyecto();
        p.codigo = req.codigo();
        p.descripcion = req.descripcion();
        if (req.anio() != null) p.anio = req.anio();
        if (req.fechaInicio() != null && req.fechaInicio().isPresent()) {
            p.fechaInicio = req.fechaInicio().get();
        }
        if (req.plazoEjecucion() != null) p.plazoEjecucion = req.plazoEjecucion();
        if (req.plazoUnidad() != null && !req.plazoUnidad().isBlank()) {
            p.plazoUnidad = PlazoUnidad.valueOf(req.plazoUnidad().toUpperCase());
        }
        p.direccionInstitucional = req.direccionInstitucional();
        p.subdireccionInstitucional = req.subdireccionInstitucional();
        if (req.estado() != null && req.estado().isPresent()) {
            p.estado = EstadoProyecto.valueOf(req.estado().get());
        }
        proyectoRepository.persist(p);
        logActividadService.emitir(usuarioId, EventoLogActividad.PROYECTO_EDITADO, "proyecto", p.publicId, Map.of());
        return ProyectoMapper.toResponse(p);
    }

    /** Plan 055: el proyecto aparece o deja de aparecer entre los ejemplos que cualquiera puede copiar. */
    @Transactional
    public ProyectoResponse marcarDisponibleParaCopiar(Long usuarioId, UUID publicId, boolean disponible) {
        if (!proyectoRepository.marcarDisponibleParaCopiar(publicId, usuarioId, disponible)) {
            throw ProblemaException.noEncontrado("Proyecto no encontrado");
        }
        Proyecto p = validarPropietario(usuarioId, publicId);
        logActividadService.emitir(usuarioId, EventoLogActividad.PROYECTO_EDITADO, "proyecto", p.publicId, Map.of());
        return ProyectoMapper.toResponse(p);
    }

    @Transactional
    public void eliminar(Long usuarioId, UUID publicId) {
        Proyecto p = bloquear(usuarioId, publicId);
        if (p.estado == EstadoProyecto.FINALIZADO) {
            throw ProblemaException.validacion(
                    "Un proyecto finalizado no se puede eliminar: cambia su estado para poder eliminarlo");
        }
        UUID eliminadoId = p.publicId;
        proyectoRepository.eliminarConContenido(p.id);
        logActividadService.emitir(usuarioId, EventoLogActividad.PROYECTO_ELIMINADO, "proyecto", eliminadoId, Map.of());
    }

    private Proyecto bloquear(Long usuarioId, UUID publicId) {
        return proyectoRepository
                .bloquearDePropietario(publicId, usuarioId)
                .orElseThrow(() -> ProblemaException.noEncontrado("Proyecto no encontrado"));
    }

    /** Valida que el proyecto pertenezca al usuario por {@code publicId} UUIDv7 (Plan 07). */
    public Proyecto validarPropietario(Long usuarioId, UUID publicId) {
        return proyectoRepository
                .findByPublicIdAndOwnerScope(publicId, usuarioId)
                .orElseThrow(() -> ProblemaException.noEncontrado("Proyecto no encontrado"));
    }

    /** Variante de compatibilidad: rutas internas que aún pasan BIGINT. */
    public Proyecto validarPropietario(Long usuarioId, Long id) {
        return proyectoRepository
                .findByIdYPropietario(id, usuarioId)
                .orElseThrow(() -> ProblemaException.noEncontrado("Proyecto no encontrado"));
    }
}
