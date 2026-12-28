package ec.uce.propuestas.proyecto.ejemplo;

import ec.uce.propuestas.common.ProblemaException;
import ec.uce.propuestas.cronograma.service.VistasCronogramaService;
import ec.uce.propuestas.insumo.service.PreciosVigentesService;
import ec.uce.propuestas.proyecto.entity.Proyecto;
import ec.uce.propuestas.proyecto.mapper.ProyectoMapper;
import ec.uce.propuestas.proyecto.repository.ProyectoRepository;
import ec.uce.propuestas.recalculo.RecalculoService;
import ec.uce.propuestas.usuario.audit.EventoLogActividad;
import ec.uce.propuestas.usuario.audit.service.LogActividadService;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import java.util.Map;
import java.util.UUID;
import org.hibernate.Session;
import org.hibernate.query.NativeQuery;

/**
 * Plan 061 — las dos formas de copiar un proyecto. Un ejemplo lo copia cualquiera y toma los precios vigentes de
 * su base central; uno propio lo duplica solo su dueño y conserva los suyos, que pueden ser negociados. Cualquier
 * otro proyecto es un 404, exista o no.
 */
@ApplicationScoped
public class CopiaProyectoService {

    private static final String EJEMPLO = "select y.id" + ProyectoEjemploService.EJEMPLOS.formatted("")
            + "and y.public_id = :proyecto for share of y";

    private static final String PROPIO =
            "select y.id from proyecto y where y.public_id = :proyecto and y.usuario_id = :usuario for share";

    @Inject
    ProyectoRepository proyectoRepository;

    @Inject
    CopiaDeProyecto copiaDeProyecto;

    @Inject
    PreciosVigentesService preciosVigentesService;

    @Inject
    RecalculoService recalculoService;

    @Inject
    VistasCronogramaService vistasCronogramaService;

    @Inject
    LogActividadService logActividadService;

    @Transactional
    public CopiaProyectoResponse copiarEjemplo(UUID ejemploId, Long usuarioId, CopiarProyectoRequest req) {
        Long origen = bloquear(consulta(EJEMPLO, ejemploId), "Proyecto de ejemplo no encontrado");
        // Los firmantes son personas de otra cuenta: no se copian.
        Long nuevo = copiaDeProyecto.copiar(origen, usuarioId, nombre(req), req.contenido(), false);
        var precios = preciosVigentesService.aplicar(nuevo);
        // Sin cambios de precio los importes ya son los del ejemplo, y no se tocan.
        if (precios.cambiados() > 0) {
            vistasCronogramaService.recalcularConservandoRevision(
                    nuevo, () -> recalculoService.recalcularHmProyecto(nuevo));
        }
        return terminar(ejemploId, nuevo, usuarioId, "ejemplo", req.contenido(), precios);
    }

    /** También para un administrador: por aquí solo copia lo suyo. */
    @Transactional
    public CopiaProyectoResponse duplicar(UUID proyectoId, Long usuarioId, CopiarProyectoRequest req) {
        Long origen =
                bloquear(consulta(PROPIO, proyectoId).setParameter("usuario", usuarioId), "Proyecto no encontrado");
        Long nuevo = copiaDeProyecto.copiar(
                origen, usuarioId, nombre(req), req.contenido(), req.contenido() == ContenidoCopia.TODO);
        return terminar(
                proyectoId, nuevo, usuarioId, "propio", req.contenido(), new PreciosVigentesService.Resultado(0, 0));
    }

    /**
     * Bloquea el original en el orden de las ediciones (proyecto y presupuestos por id, plan 053), pero
     * compartido: dos copias van a la vez y una edición espera. Si alguien lo retira o lo borra mientras tanto,
     * la condición se vuelve a comprobar y es un 404.
     */
    private Long bloquear(NativeQuery<Long> proyecto, String mensaje) {
        Long id = proyecto.getResultStream().findFirst().orElseThrow(() -> ProblemaException.noEncontrado(mensaje));
        em().createNativeQuery("select id from presupuesto where proyecto_id = ?1 order by id for share")
                .setParameter(1, id)
                .getResultList();
        return id;
    }

    private NativeQuery<Long> consulta(String sql, UUID proyecto) {
        return em().createNativeQuery(sql, Long.class).setParameter("proyecto", proyecto);
    }

    private static String nombre(CopiarProyectoRequest req) {
        return req.nombre() == null || req.nombre().isBlank()
                ? null
                : req.nombre().strip();
    }

    private CopiaProyectoResponse terminar(
            UUID original,
            Long nuevo,
            Long usuarioId,
            String origen,
            ContenidoCopia contenido,
            PreciosVigentesService.Resultado precios) {
        Proyecto copia = proyectoRepository.findById(nuevo);
        logActividadService.emitir(
                usuarioId,
                EventoLogActividad.PROYECTO_DUPLICADO,
                "proyecto",
                copia.publicId,
                Map.of(
                        "proyectoOrigenId",
                        original,
                        "proyectoDuplicadoId",
                        copia.publicId,
                        "origen",
                        origen,
                        "contenido",
                        contenido.name(),
                        "preciosActualizados",
                        precios.cambiados()));
        return new CopiaProyectoResponse(ProyectoMapper.toResponse(copia), precios.cambiados(), precios.sinCentral());
    }

    private Session em() {
        return proyectoRepository.getEntityManager().unwrap(Session.class);
    }
}
