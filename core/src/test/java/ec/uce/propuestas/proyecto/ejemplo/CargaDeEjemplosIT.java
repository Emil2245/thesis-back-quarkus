package ec.uce.propuestas.proyecto.ejemplo;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import ec.uce.propuestas.support.ProyectosSembrados;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import java.util.List;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Plan 055: la carga de {@code semillas/} dice si los ejemplos se pueden copiar de verdad. */
@QuarkusTest
class CargaDeEjemplosIT {

    private static final String OTRO_ADMIN = "john@uce.edu.ec";

    @Inject
    DataSource ds;

    @Inject
    ProyectoEjemploService ejemplos;

    ProyectosSembrados base;

    /** Con LICO y RE-CEP ya cargados en la cuenta del administrador; falta Tulcán. */
    @BeforeEach
    void migrar() {
        base = ProyectosSembrados.migrar(ds);
    }

    @Test
    void carga_los_que_faltan_y_repetirla_no_cambia_nada() {
        assertEquals("Disponibles para copiar: 3 de 3", ultimo(base.cargarEjemplos(ProyectosSembrados.ADMIN)));
        assertEquals(3, ejemplos.listar().size());

        assertEquals("Disponibles para copiar: 3 de 3", ultimo(base.cargarEjemplos(ProyectosSembrados.ADMIN)));
        assertEquals(3, ejemplos.listar().size());
    }

    @Test
    void uno_desmarcado_por_su_dueno_se_avisa_y_se_queda_asi() {
        base.ejecutar(
                "UPDATE proyecto SET disponible_para_copiar = false WHERE codigo = '" + ProyectosSembrados.LICO + "'");

        List<String> avisos = base.cargarEjemplos(ProyectosSembrados.ADMIN);

        assertTrue(
                avisos.contains(ProyectosSembrados.LICO + ": " + ProyectosSembrados.ADMIN
                        + " lo retiró de los ejemplos; se queda así"),
                avisos.toString());
        assertEquals("Disponibles para copiar: 2 de 3", ultimo(avisos));
        assertEquals(2, ejemplos.listar().size());
    }

    @Test
    void falla_si_el_dueno_ya_no_es_administrador_activo() {
        base.ejecutar("UPDATE usuario SET rol = 'SUPER_ADMIN' WHERE email = '" + OTRO_ADMIN + "'");
        // Tulcán sí se podría cargar en esta cuenta; tampoco debe quedar.
        base.ejecutar("UPDATE proyecto SET codigo = 'CMT-JOHN' WHERE codigo = '" + ProyectosSembrados.TULCAN + "'");
        for (String cambio : List.of("rol = 'USUARIO'", "rol = 'SUPER_ADMIN', activo = false")) {
            base.ejecutar("UPDATE usuario SET " + cambio + " WHERE email = '" + ProyectosSembrados.ADMIN + "'");
            falla(
                    OTRO_ADMIN,
                    ProyectosSembrados.LICO + ": ya está cargado en " + ProyectosSembrados.ADMIN,
                    ProyectosSembrados.RECEP + ": ya está cargado en " + ProyectosSembrados.ADMIN);
        }
    }

    @Test
    void falla_si_otro_proyecto_de_la_cuenta_ocupa_el_codigo_sin_estar_marcado() {
        base.ejecutar("UPDATE proyecto SET usuario_id = (SELECT id FROM usuario WHERE email = '"
                + ProyectosSembrados.ADMIN + "') WHERE codigo = '" + ProyectosSembrados.TULCAN + "'");

        falla(ProyectosSembrados.ADMIN, ProyectosSembrados.TULCAN + ": otro proyecto de " + ProyectosSembrados.ADMIN);

        // Marcado sí se ve, aunque no sea el de la semilla.
        base.ejecutar(
                "UPDATE proyecto SET disponible_para_copiar = true WHERE codigo = '" + ProyectosSembrados.TULCAN + "'");
        assertEquals("Disponibles para copiar: 3 de 3", ultimo(base.cargarEjemplos(ProyectosSembrados.ADMIN)));
        assertEquals(3, ejemplos.listar().size());
    }

    /** Y no queda nada de lo que sí se podía cargar. */
    private void falla(String cuenta, String... motivos) {
        List<String> antes = base.leer("SELECT public_id FROM proyecto ORDER BY id");
        String error = assertThrows(IllegalStateException.class, () -> base.cargarEjemplos(cuenta))
                .getMessage();
        for (String motivo : motivos) assertTrue(error.contains(motivo), error);
        assertEquals(antes, base.leer("SELECT public_id FROM proyecto ORDER BY id"));
    }

    private static String ultimo(List<String> avisos) {
        return avisos.getLast();
    }
}
