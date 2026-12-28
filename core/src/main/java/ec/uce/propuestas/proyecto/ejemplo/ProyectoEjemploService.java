package ec.uce.propuestas.proyecto.ejemplo;

import ec.uce.propuestas.proyecto.repository.ProyectoRepository;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.UUID;
import org.hibernate.Session;

/** Plan 055 — un ejemplo es un proyecto marcado de un administrador activo. Lo copia {@link CopiaProyectoService}. */
@ApplicationScoped
public class ProyectoEjemploService {

    /** Tras {@code %s} va lo que haya que juntar; quien la usa sigue con {@code and …}. */
    static final String EJEMPLOS = " from proyecto y join usuario u on u.id = y.usuario_id "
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

    private Session em() {
        return proyectoRepository.getEntityManager().unwrap(Session.class);
    }
}
