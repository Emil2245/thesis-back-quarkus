package ec.uce.propuestas.recalculo;

import ec.uce.propuestas.apu.repository.ApuRepository;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.runtime.StartupEvent;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import jakarta.inject.Inject;
import java.util.List;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.jboss.logging.Logger;

/**
 * Recalcula una sola vez los proyectos que una migración dejó en {@code recalculo_pendiente} porque
 * cambió una regla del motor (plan 046). Sin esto, los costos guardados con la regla anterior se
 * mezclarían con los nuevos en pantalla y en los documentos.
 *
 * <p>Cada proyecto va en su propia transacción. Con varias réplicas, {@code SKIP LOCKED} evita que dos
 * hagan el mismo trabajo. Si un proyecto falla queda en la lista para el próximo arranque.
 */
@ApplicationScoped
public class RecalculoPendiente {

    private static final Logger LOG = Logger.getLogger(RecalculoPendiente.class);
    private static final int SEGUNDOS_POR_PROYECTO = 300;

    @Inject
    ApuRepository apuRepository;

    @Inject
    RecalculoService recalculoService;

    @ConfigProperty(name = "quarkus.flyway.migrate-at-start")
    boolean migraAlArrancar;

    void alArrancar(@Observes StartupEvent evento) {
        // Sin migraciones al arrancar, el esquema lo gestiona otro y la tabla puede no existir todavía.
        if (migraAlArrancar) procesar();
    }

    /** Devuelve cuántos proyectos recalculó. */
    public int procesar() {
        List<?> pendientes = QuarkusTransaction.requiringNew()
                .call(() -> apuRepository
                        .getEntityManager()
                        .createNativeQuery("select proyecto_id from recalculo_pendiente order by proyecto_id")
                        .getResultList());
        int hechos = 0;
        for (Object id : pendientes) {
            Long proyectoId = ((Number) id).longValue();
            try {
                boolean hecho = QuarkusTransaction.requiringNew()
                        .timeout(SEGUNDOS_POR_PROYECTO)
                        .call(() -> recalcular(proyectoId));
                if (hecho) hechos++;
            } catch (RuntimeException e) {
                LOG.errorf(
                        e, "No se pudo recalcular el proyecto %d; se reintentará en el próximo arranque", proyectoId);
            }
        }
        if (hechos > 0) LOG.infof("Proyectos recalculados con la regla de redondeo vigente: %d", hechos);
        return hechos;
    }

    private boolean recalcular(Long proyectoId) {
        boolean libre = !apuRepository
                .getEntityManager()
                .createNativeQuery(
                        "select proyecto_id from recalculo_pendiente where proyecto_id = ?1 for update skip locked")
                .setParameter(1, proyectoId)
                .getResultList()
                .isEmpty();
        if (!libre) return false;
        apuRepository.lockProyectoCi(proyectoId);
        recalculoService.recalcularHmProyecto(proyectoId);
        apuRepository
                .getEntityManager()
                .createNativeQuery("delete from recalculo_pendiente where proyecto_id = ?1")
                .setParameter(1, proyectoId)
                .executeUpdate();
        return true;
    }
}
