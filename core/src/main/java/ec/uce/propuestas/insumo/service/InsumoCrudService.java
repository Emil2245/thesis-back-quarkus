package ec.uce.propuestas.insumo.service;

import ec.uce.propuestas.apu.repository.ApuRepository;
import ec.uce.propuestas.common.ProblemaException;
import ec.uce.propuestas.common.ReglaPrecio;
import ec.uce.propuestas.insumo.dto.InsumoCrearRequest;
import ec.uce.propuestas.insumo.dto.InsumoEditarRequest;
import ec.uce.propuestas.insumo.dto.InsumoResponse;
import ec.uce.propuestas.insumo.entity.BaseInsumos;
import ec.uce.propuestas.insumo.entity.Insumo;
import ec.uce.propuestas.insumo.entity.TipoBase;
import ec.uce.propuestas.insumo.entity.TipoInsumo;
import ec.uce.propuestas.insumo.mapper.InsumoMapper;
import ec.uce.propuestas.insumo.repository.BaseInsumosRepository;
import ec.uce.propuestas.insumo.repository.InsumoRepository;
import ec.uce.propuestas.plantilla.repository.PlantillaApuRepository;
import ec.uce.propuestas.proyecto.entity.Proyecto;
import ec.uce.propuestas.proyecto.repository.ProyectoRepository;
import ec.uce.propuestas.recalculo.Alcance;
import ec.uce.propuestas.recalculo.RecalculoService;
import ec.uce.propuestas.usuario.audit.EventoLogActividad;
import ec.uce.propuestas.usuario.audit.service.LogActividadService;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import java.time.Instant;
import java.util.Map;
import java.util.TreeSet;
import java.util.UUID;

/**
 * CRUD de insumo con reglas D-06 (unidad fija 'h' para MO/Equipo y restricciones
 * de edición de unidad), D-08 (no eliminar si está referenciado) y unicidad de
 * (base, codigo). El código se puede cambiar siempre; el tipo, solo si nada usa el
 * insumo (plan 066). Fallos -> {@link ProblemaException}.
 *
 * <p>Plan 07 — el {@code insumoId} de los métodos públicos es el {@code publicId}
 * UUIDv7 (identidad externa inmutable). El seam resuelve UUID → BIGINT interno
 * vía {@link InsumoRepository#findByPublicIdAndBase} dentro de la base indicada.
 * El resto del flujo opera con BIGINTs internos.</p>
 */
@ApplicationScoped
public class InsumoCrudService {

    @Inject
    InsumoRepository insumoRepository;

    @Inject
    RecalculoService recalculoService;

    @Inject
    ApuRepository apuRepository;

    @Inject
    PlantillaApuRepository plantillaApuRepository;

    @Inject
    BaseInsumosRepository baseInsumosRepository;

    @Inject
    ProyectoRepository proyectoRepository;

    @Inject
    LogActividadService logActividadService;

    @Transactional
    public InsumoResponse crear(Long baseId, InsumoCrearRequest req) {
        return crear(baseId, req, true);
    }

    InsumoResponse crearDesdeImportacion(Long baseId, InsumoCrearRequest req) {
        return crear(baseId, req, false);
    }

    private InsumoResponse crear(Long baseId, InsumoCrearRequest req, boolean emitirAuditoria) {
        exigirCodigoLibre(baseId, req.codigo());
        Insumo e = new Insumo();
        e.baseId = baseId;
        e.codigo = req.codigo();
        e.tipo = req.tipo();
        e.descripcion = req.descripcion();
        aplicarUnidad(e, req.tipo(), req.unidad());
        e.precioUnitario = req.precioUnitario();
        insumoRepository.persist(e);
        insumoRepository.flush();
        if (emitirAuditoria) {
            // Sin el código: es texto del usuario y el evento ya identifica el insumo (H-5.2).
            emitirSiBaseProyecto(e, EventoLogActividad.INSUMO_CREADO, Map.of("tipo", e.tipo.name()));
        }
        return InsumoMapper.toResponse(e);
    }

    /**
     * Plan 07 — el caller pasa el {@code publicId} UUIDv7 del insumo y la base
     * (ya validada por owner en la capa de resource). El seam resuelve UUID →
     * BIGINT interno antes de mutar.
     */
    @Transactional
    public InsumoResponse actualizar(Long baseId, UUID insumoPublicId, InsumoEditarRequest req) {
        Insumo e = bloquearYLeer(baseId, insumoPublicId);
        ReglaPrecio.validarDecimales(req.precioUnitario(), e.precioUnitario);
        guardarCambios(e, req);
        recalculoService.recalcular(new Alcance.Insumo(e.id));
        return InsumoMapper.toResponse(e);
    }

    /** El CSV sí puede traer un precio nuevo con hasta 6 decimales. No recalcula: lo hace la importación al final. */
    void actualizarDesdeImportacion(Long baseId, UUID insumoPublicId, InsumoEditarRequest req) {
        guardarCambios(bloquearYLeer(baseId, insumoPublicId), req);
    }

    private void guardarCambios(Insumo e, InsumoEditarRequest req) {
        if (req.codigo() != null && !req.codigo().equals(e.codigo)) exigirCodigoLibre(e.baseId, req.codigo());
        if (req.tipo() != null && req.tipo() != e.tipo) exigirSinUso(e);
        IdentidadInsumo antes = IdentidadInsumo.de(e);
        String descripcionAnterior = e.descripcion;
        String unidadAnterior = e.unidad;
        if (req.codigo() != null) e.codigo = req.codigo();
        if (req.tipo() != null) e.tipo = req.tipo();
        e.descripcion = req.descripcion();
        aplicarUnidad(e, e.tipo, req.unidad());
        if (!antes.esDe(e)) e.insumoCentralId = null; // El usuario lo convirtió en otro (plan 060).
        if (e.precioUnitario.compareTo(req.precioUnitario()) != 0) e.updatedAt = Instant.now();
        e.precioUnitario = req.precioUnitario();
        insumoRepository.persist(e);
        insumoRepository.flush();
        // Las filas de APU repiten los dos textos, y de ellas salen los documentos.
        if (!e.descripcion.equals(descripcionAnterior)) insumoRepository.copiarDescripcionAFilas(e);
        if (!e.unidad.equals(unidadAnterior)) insumoRepository.copiarUnidadAFilas(e);
        emitirSiBaseProyecto(e, EventoLogActividad.INSUMO_EDITADO, Map.of());
    }

    private void exigirCodigoLibre(Long baseId, String codigo) {
        if (insumoRepository.findByBaseYcodigo(baseId, codigo).isPresent()) {
            throw ProblemaException.validacion("Código duplicado en esta base");
        }
    }

    /**
     * El tipo decide la fórmula de la fila, su bloque y la base de la herramienta menor. Con el proyecto bloqueado
     * ({@link #bloquearYLeer}), ninguna otra petición puede agregarlo a un APU entre esta comprobación y el guardado.
     */
    private void exigirSinUso(Insumo e) {
        long apus = insumoRepository.contarApuQueUsan(e.id);
        if (apus > 0) {
            throw ProblemaException.conflicto(
                    "insumo-en-uso",
                    "No se puede cambiar el tipo: el insumo se usa en " + apus
                            + " APU, contando todas las versiones. Crea otro insumo con el tipo correcto y"
                            + " reemplázalo en esos APU");
        }
        long plantillas = contarPlantillasQueUsan(e);
        if (plantillas > 0) {
            throw ProblemaException.conflicto(
                    "insumo-en-uso",
                    "No se puede cambiar el tipo: el insumo se usa en " + plantillas
                            + (plantillas == 1 ? " plantilla" : " plantillas")
                            + " de APU. Crea otro insumo con el tipo correcto");
        }
    }

    /**
     * Las plantillas que toman su insumo de esta base: de una central, cualquiera; de una personal, las de su dueño.
     * Con otro tipo no lo reconocerían y su fila quedaría pendiente. Las de un insumo de un proyecto no cuentan: nunca
     * lo nombran a él, sino al central del que vino o su texto.
     */
    private long contarPlantillasQueUsan(Insumo e) {
        BaseInsumos base = baseInsumosRepository.findById(e.baseId);
        if (base == null || base.tipo == TipoBase.PROYECTO) return 0;
        IdentidadInsumo identidad = IdentidadInsumo.de(e);
        return plantillaApuRepository
                .lineasQueNombran(e.publicId, e.tipo.name(), CodigoDerivado.raiz(e.codigo), base.usuarioId)
                .stream()
                .filter(l -> l.nombraAlCentral()
                        || l.descripcion() == null
                        || l.unidad() == null
                        || identidad.equals(new IdentidadInsumo(e.tipo, l.descripcion(), l.unidad())))
                .map(l -> l.plantillaId())
                .distinct()
                .count();
    }

    /** D-08: no permite borrar si el insumo está vinculado a un APU. */
    @Transactional
    public void eliminar(Long baseId, UUID insumoPublicId) {
        Insumo e = bloquearYLeer(baseId, insumoPublicId);
        long usos = insumoRepository.contarUsosEnApuDetalle(e.id);
        if (usos > 0) {
            throw ProblemaException.conflicto(
                    "insumo-en-uso",
                    "No se puede eliminar el insumo: está referenciado en " + usos + " parte(s) de APU");
        }
        insumoRepository.delete(e);
        emitirSiBaseProyecto(e, EventoLogActividad.INSUMO_ELIMINADO, Map.of());
    }

    /**
     * Bloquea los proyectos que usan el insumo y lo lee otra vez: mientras esperaba, otra petición pudo
     * cambiarlo (los APU saldrían con el precio viejo) o borrarlo (404).
     */
    private Insumo bloquearYLeer(Long baseId, UUID insumoPublicId) {
        Insumo previo = validarExistencia(baseId, insumoPublicId);
        TreeSet<Long> proyectos = new TreeSet<>(apuRepository.proyectosQueHeredanInsumo(previo.id));
        BaseInsumos base = baseInsumosRepository.findById(previo.baseId);
        if (base != null && base.tipo == TipoBase.PROYECTO && base.proyectoId != null) {
            proyectos.add(base.proyectoId);
        }
        proyectos.forEach(apuRepository::lockProyectoCi);
        // Sin soltarlo, la sesión devolvería la copia que ya tiene.
        insumoRepository.getEntityManager().detach(previo);
        return validarExistencia(baseId, insumoPublicId);
    }

    private Insumo validarExistencia(Long baseId, UUID insumoPublicId) {
        return insumoRepository
                .findByPublicIdAndBase(insumoPublicId, baseId)
                .orElseThrow(() -> ProblemaException.noEncontrado("Insumo no encontrado en esta base"));
    }

    private void emitirSiBaseProyecto(Insumo insumo, EventoLogActividad evento, Map<String, Object> detalle) {
        BaseInsumos base = baseInsumosRepository.findById(insumo.baseId);
        if (base == null || base.tipo != TipoBase.PROYECTO || base.proyectoId == null) {
            return;
        }
        Proyecto proyecto = proyectoRepository.findById(base.proyectoId);
        Long usuarioId = proyecto == null ? null : proyecto.usuarioId;
        logActividadService.emitir(usuarioId, evento, "insumo", insumo.publicId, detalle);
    }

    private void aplicarUnidad(Insumo e, TipoInsumo tipo, String unidad) {
        // D-06: unidad es no editable para MO/Equipo (siempre 'h').
        if (TipoInsumo.esUnidadFijaH(tipo)) {
            e.unidad = "h";
        } else if (unidad == null || unidad.isBlank()) {
            throw ProblemaException.validacion("Unidad requerida");
        } else {
            e.unidad = unidad;
        }
    }
}
