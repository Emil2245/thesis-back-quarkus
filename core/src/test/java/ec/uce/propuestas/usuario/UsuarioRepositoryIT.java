package ec.uce.propuestas.usuario;

import static org.junit.jupiter.api.Assertions.assertFalse;

import io.quarkus.test.junit.QuarkusTest;
import jakarta.enterprise.context.control.ActivateRequestContext;
import jakarta.inject.Inject;
import org.hibernate.engine.spi.SessionImplementor;
import org.junit.jupiter.api.Test;

@QuarkusTest
class UsuarioRepositoryIT {

    @Inject
    UsuarioRepository usuarios;

    /** El filtro la usa antes de que la petición abra su transacción, que pide otra conexión. */
    @Test
    @ActivateRequestContext
    void buscar_el_acceso_no_retiene_la_conexion() {
        usuarios.buscarAcceso("nadie@ex.com");

        assertFalse(usuarios.getEntityManager()
                .unwrap(SessionImplementor.class)
                .getJdbcCoordinator()
                .getLogicalConnection()
                .isPhysicallyConnected());
    }
}
