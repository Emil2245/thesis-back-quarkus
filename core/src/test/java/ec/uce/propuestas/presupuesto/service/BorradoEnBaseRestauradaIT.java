package ec.uce.propuestas.presupuesto.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import ec.uce.propuestas.proyecto.service.ProyectoService;
import ec.uce.propuestas.support.ProyectosSembrados;
import ec.uce.propuestas.support.ProyectosSembrados.Version;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import java.util.List;
import java.util.UUID;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Plan 056: borrar no puede depender del orden en que se crearon las FK. PostgreSQL ejecuta sus cascadas en ese
 * orden, y {@code pg_restore} las crea por nombre, no como las migraciones.
 */
@QuarkusTest
class BorradoEnBaseRestauradaIT {

    /** El orden de {@code pg_dump}: por nombre de la restricción y, si coincide, de la tabla. */
    private static final String RECREAR_FK_COMO_PG_RESTORE = """
            DO $$
            DECLARE f record;
            BEGIN
              FOR f IN SELECT conname, conrelid::regclass AS tabla, pg_get_constraintdef(oid) AS definicion
                       FROM pg_constraint WHERE contype = 'f'
                       ORDER BY conname COLLATE "C", conrelid::regclass::text COLLATE "C"
              LOOP
                EXECUTE format('ALTER TABLE %s DROP CONSTRAINT %I', f.tabla, f.conname);
                EXECUTE format('ALTER TABLE %s ADD CONSTRAINT %I %s', f.tabla, f.conname, f.definicion);
              END LOOP;
            END $$
            """;

    @Inject
    DataSource ds;

    @Inject
    VersionadoService versiones;

    @Inject
    ProyectoService proyectos;

    @Inject
    CapituloService capitulos;

    @Inject
    RubroService rubros;

    ProyectosSembrados base;
    Version primera;
    Version segunda;

    @BeforeEach
    void restaurar() {
        base = ProyectosSembrados.migrar(ds);
        base.ejecutar(RECREAR_FK_COMO_PG_RESTORE);
        primera = base.version(ProyectosSembrados.LICO, 1);
        segunda = base.version(ProyectosSembrados.LICO, 2);
    }

    /** Si deja de fallar, el orden malo ya no se está reproduciendo y las demás pruebas no prueban nada. */
    @Test
    void la_cascada_sola_falla_en_este_orden() {
        assertRestringe("DELETE FROM presupuesto WHERE id = " + primera.id());
    }

    @Test
    void se_borra_una_version_y_la_otra_no_cambia() {
        Version sobra = noVigente();
        Version queda = sobra.id() == primera.id() ? segunda : primera;
        List<String> antes = base.contenidoDeVersion(queda.id());

        versiones.eliminar(sobra.publicId(), sobra.usuarioId());

        assertEquals(List.of(), base.contenidoDeVersion(sobra.id()));
        assertEquals("0", contar("apu WHERE presupuesto_id = " + sobra.id()));
        assertEquals(antes, base.contenidoDeVersion(queda.id()));
    }

    @Test
    void se_borra_un_proyecto_con_todas_sus_versiones() {
        base.ejecutar("UPDATE proyecto SET estado = 'BORRADOR' WHERE id = " + primera.proyectoId());

        proyectos.eliminar(primera.usuarioId(), primera.proyecto());

        assertEquals("0", contar("presupuesto WHERE proyecto_id = " + primera.proyectoId()));
        assertEquals("0", contar("base_insumos WHERE proyecto_id = " + primera.proyectoId()));
    }

    @Test
    void al_borrar_rubros_y_capitulos_quedan_sus_apu_y_uno_en_uso_no_se_puede_borrar() {
        String deLaVersion = "apu WHERE presupuesto_id = " + primera.id();
        String apus = contar(deLaVersion);
        String[] rubro = base.leer("SELECT concat_ws('|', r.public_id, c.public_id, r.apu_id) FROM rubro r "
                        + "JOIN capitulo c ON c.id = r.capitulo_id WHERE c.presupuesto_id = " + primera.id()
                        + " ORDER BY r.id")
                .getFirst()
                .split("\\|");
        UUID capitulo = UUID.fromString(rubro[1]);
        String borrarApu = "DELETE FROM apu WHERE id = " + rubro[2];
        assertRestringe(borrarApu);

        rubros.eliminar(primera.publicId(), capitulo, UUID.fromString(rubro[0]), primera.usuarioId());
        base.ejecutar(borrarApu);
        capitulos.eliminar(primera.publicId(), capitulo, primera.usuarioId());

        assertEquals(Integer.parseInt(apus) - 1, Integer.parseInt(contar(deLaVersion)));
    }

    private void assertRestringe(String sql) {
        var fallo = assertThrows(IllegalStateException.class, () -> base.ejecutar(sql));
        assertTrue(fallo.getMessage().contains("rubro_apu_id_fkey"), fallo.getMessage());
    }

    private Version noVigente() {
        return base.leer("SELECT es_vigente::text FROM presupuesto WHERE id = " + primera.id())
                        .getFirst()
                        .equals("true")
                ? segunda
                : primera;
    }

    private String contar(String desde) {
        return base.leer("SELECT count(*) FROM " + desde).getFirst();
    }
}
