package ec.uce.propuestas.proyecto.ejemplo;

import ec.uce.propuestas.common.ProblemaException;
import ec.uce.propuestas.proyecto.dto.ProyectoResponse;
import ec.uce.propuestas.proyecto.entity.Proyecto;
import ec.uce.propuestas.proyecto.mapper.ProyectoMapper;
import ec.uce.propuestas.proyecto.repository.ProyectoRepository;
import ec.uce.propuestas.usuario.audit.EventoLogActividad;
import ec.uce.propuestas.usuario.audit.service.LogActividadService;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.hibernate.Session;

/** Plan 055 — un ejemplo es un proyecto marcado de un administrador activo. Lo demás no se ve ni se copia. */
@ApplicationScoped
public class ProyectoEjemploService {

    private static final String EJEMPLOS = " from proyecto y join usuario u on u.id = y.usuario_id "
            + "and u.rol = 'SUPER_ADMIN' and u.activo %s where y.disponible_para_copiar ";

    private static final String FICHAS = "select y.public_id, y.nombre_proyecto, y.codigo, y.descripcion, "
            + "coalesce(p.total, 0), (select count(*) from apu a where a.presupuesto_id = p.id), "
            + "(select count(*) from presupuesto v where v.proyecto_id = y.id), "
            + "coalesce(k.numero_periodos, y.plazo_ejecucion), "
            + "case when k.id is null then y.plazo_unidad else k.unidad_tiempo end"
            + EJEMPLOS.formatted("left join presupuesto p on p.proyecto_id = y.id and p.es_vigente "
                    + "left join cronograma k on k.presupuesto_id = p.id")
            + "order by y.nombre_proyecto, y.id";

    @Inject
    ProyectoRepository proyectoRepository;

    @Inject
    CopiaDeProyecto copiaDeProyecto;

    @Inject
    LogActividadService logActividadService;

    @Transactional
    public List<ProyectoEjemploResponse> listar() {
        return em().createNativeQuery(FICHAS, Object[].class).getResultList().stream()
                .map(f -> new ProyectoEjemploResponse(
                        (UUID) f[0],
                        (String) f[1],
                        (String) f[2],
                        (String) f[3],
                        ((BigDecimal) f[4]).setScale(6, RoundingMode.HALF_UP).toPlainString(),
                        ((Number) f[5]).longValue(),
                        ((Number) f[6]).longValue(),
                        f[7] == null ? null : ((Number) f[7]).intValue(),
                        (String) f[8]))
                .toList();
    }

    @Transactional
    public ProyectoResponse copiar(UUID ejemploId, Long usuarioId, String nombre) {
        Long origen = bloquear(ejemploId);
        Long nuevo =
                copiaDeProyecto.copiar(origen, usuarioId, nombre == null || nombre.isBlank() ? null : nombre.strip());
        Proyecto copia = proyectoRepository.findById(nuevo);
        logActividadService.emitir(
                usuarioId,
                EventoLogActividad.PROYECTO_DUPLICADO,
                "proyecto",
                copia.publicId,
                Map.of("proyectoOrigenId", ejemploId, "proyectoDuplicadoId", copia.publicId));
        return ProyectoMapper.toResponse(copia);
    }

    /**
     * Bloquea el original en el orden de las ediciones (proyecto y presupuestos por id, plan 053), pero
     * compartido: dos copias van a la vez y una edición espera. Si alguien lo retira mientras tanto, la
     * condición se vuelve a comprobar y es un 404.
     */
    private Long bloquear(UUID ejemploId) {
        Session em = em();
        Long id = em.createNativeQuery(
                        "select y.id" + EJEMPLOS.formatted("") + "and y.public_id = ?1 for share of y", Long.class)
                .setParameter(1, ejemploId)
                .getResultStream()
                .findFirst()
                .orElseThrow(() -> ProblemaException.noEncontrado("Proyecto de ejemplo no encontrado"));
        em.createNativeQuery("select id from presupuesto where proyecto_id = ?1 order by id for share")
                .setParameter(1, id)
                .getResultList();
        return id;
    }

    private Session em() {
        return proyectoRepository.getEntityManager().unwrap(Session.class);
    }
}
