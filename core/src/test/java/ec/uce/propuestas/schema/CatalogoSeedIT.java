package ec.uce.propuestas.schema;

import static io.restassured.RestAssured.given;
import static io.restassured.http.ContentType.JSON;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import ec.uce.propuestas.support.CuentasDePrueba;
import ec.uce.propuestas.support.ProyectosSembrados;
import io.quarkus.test.junit.QuarkusTest;
import io.restassured.specification.RequestSpecification;
import jakarta.inject.Inject;
import java.util.List;
import java.util.Map;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;

/** {@code semillas/catalogo/}: las tres bases centrales y las plantillas de APU del sistema (planes 059 y 060). */
@QuarkusTest
class CatalogoSeedIT {

    private static final String TULCAN = "0192f6c4-7c8a-7abc-8101-010000000001";
    private static final String LICO = "0192f6c4-7c8a-7abc-8102-010000000001";

    private static final String TODO = "SELECT to_jsonb(b)::text FROM base_insumos b UNION ALL "
            + "SELECT to_jsonb(i)::text FROM insumo i UNION ALL SELECT to_jsonb(p)::text FROM plantilla_apu p ORDER BY 1";

    private static final String LINEAS =
            "FROM plantilla_apu p, jsonb_path_query(p.snapshot_secciones, '$.secciones[*].lineas[*]') l ";

    @Inject
    DataSource ds;

    @Test
    void se_carga_sin_cuentas_ni_ejemplos_y_cada_base_dice_de_donde_sale() {
        ProyectosSembrados base = ProyectosSembrados.vacia(ds);
        base.cargarCatalogo();

        // En este orden: un insumo se busca primero en la base central más antigua.
        assertEquals(
                List.of(
                        "Centro Médico Tulcán (COTO-CSB-TU-2025-001, IESS)|2025-05-15|621",
                        "Cubiertas UPEC (LICO-UPEC-2026-004)|2026-10-20|25",
                        "Estancia académica UPEC (RE-CEP-UPEC-2025-014)|2025-11-25|607"),
                base.leer("SELECT concat_ws('|', b.nombre, (i.updated_at AT TIME ZONE 'America/Guayaquil')::date, "
                        + "count(*)) FROM insumo i JOIN base_insumos b ON b.id = i.base_id WHERE b.tipo = 'CENTRAL' "
                        + "GROUP BY b.nombre, (i.updated_at AT TIME ZONE 'America/Guayaquil')::date "
                        + "ORDER BY min(i.id)"));
        assertEquals(
                List.of(),
                base.leer(
                        "SELECT string_agg(codigo, ' y ') FROM insumo "
                                + "GROUP BY base_id, tipo, lower(descripcion), lower(unidad), precio_unitario HAVING count(*) > 1"),
                "el mismo insumo, con el mismo precio y dos códigos, dentro de una base");
        assertEquals(
                List.of("0|0|0"),
                base.leer("SELECT concat_ws('|', (SELECT count(*) FROM usuario), (SELECT count(*) FROM proyecto), "
                        + "(SELECT count(*) FROM insumo WHERE insumo_central_id IS NOT NULL))"));
        // El catálogo de unidades las sugiere todas; solo cambia la mayúscula de Kg, U y L.
        assertEquals(
                List.of(),
                base.leer("SELECT DISTINCT unidad FROM insumo "
                        + "WHERE lower(unidad) NOT IN (SELECT codigo FROM unidad_catalogo)"));
    }

    @Test
    void las_12_plantillas_no_llevan_precios_y_encuentran_sus_insumos_en_tulcan() {
        ProyectosSembrados base = ProyectosSembrados.vacia(ds);
        base.cargarCatalogo();

        assertEquals(
                List.of("12|12"),
                base.leer(
                        "SELECT concat_ws('|', count(*), count(*) FILTER (WHERE tipo = 'SISTEMA')) FROM plantilla_apu"));
        // Cada línea es herramienta menor o nombra un insumo del mismo tipo; gana el más antiguo.
        assertEquals(
                List.of("53|53"),
                base.leer("SELECT concat_ws('|', count(*), count(*) FILTER (WHERE b.public_id = '" + TULCAN + "')) "
                        + "FROM (SELECT (SELECT min(i.id) FROM insumo i WHERE i.codigo = l->>'insumoCodigo' "
                        + "AND i.tipo = s->>'tipo') AS insumo FROM plantilla_apu p, "
                        + "jsonb_path_query(p.snapshot_secciones, '$.secciones[*]') s, "
                        + "jsonb_array_elements(s->'lineas') l WHERE l->'esHerramientaMenor' IS DISTINCT FROM 'true') x "
                        + "LEFT JOIN insumo i ON i.id = x.insumo LEFT JOIN base_insumos b ON b.id = i.base_id"));
        assertEquals(
                List.of(),
                base.leer("SELECT p.nombre || l " + LINEAS + "CROSS JOIN jsonb_each(l) c "
                        + "WHERE c.key ~* 'precio|costo|tarifa|insumoId|apuId' AND c.value <> 'null'"));
    }

    /** Todo por la API, como lo haría un administrador: así consta en la bitácora lo que borró. */
    @Test
    void repetir_la_carga_respeta_lo_que_un_administrador_cambio_o_borro() {
        ProyectosSembrados base = ProyectosSembrados.vacia(ds);
        CuentasDePrueba.crear(ds);
        base.cargarCatalogo();
        String token = given().contentType(JSON)
                .body(Map.of("email", CuentasDePrueba.ADMIN, "password", "admin", "recordarSesion", false))
                .post("/api/v1/auth/login")
                .then()
                .statusCode(200)
                .extract()
                .path("accessToken");
        String bases = "/api/v1/admin/bases-centrales/";

        String peon = deTulcan(base, "MO-002");
        admin(token)
                .body(Map.of("descripcion", "Peón (EO E2)", "unidad", "h", "precioUnitario", "4.50"))
                .put(bases + TULCAN + "/insumos/" + peon)
                .then()
                .statusCode(200);
        admin(token)
                .delete(bases + TULCAN + "/insumos/" + deTulcan(base, "MA-003"))
                .then()
                .statusCode(204);
        admin(token).post(bases + LICO + "/archivar").then().statusCode(200);
        admin(token).delete(bases + LICO).then().statusCode(204);
        admin(token)
                .delete("/api/v1/admin/plantillas-apu/0192f6c4-7c8a-7abc-8000-000000002010")
                .then()
                .statusCode(204);
        List<String> antes = base.leer(TODO);

        List<String> avisos = base.cargarCatalogo();

        assertEquals(antes, base.leer(TODO));
        assertEquals(
                List.of("4.500000"), base.leer("SELECT precio_unitario FROM insumo WHERE public_id = '" + peon + "'"));
        assertEquals(
                List.of("620|607"),
                base.leer("SELECT string_agg(n::text, '|') FROM (SELECT count(*) n FROM insumo "
                        + "GROUP BY base_id ORDER BY base_id) x"));
        assertTrue(
                avisos.contains("Base central «Cubiertas UPEC (LICO-UPEC-2026-004)»: un administrador la borró; "
                        + "no se repone"),
                avisos.toString());
        assertEquals("Plantillas de APU: 0 cargadas de 12", avisos.getLast());
    }

    private static RequestSpecification admin(String token) {
        return given().contentType(JSON).header("Authorization", "Bearer " + token);
    }

    private static String deTulcan(ProyectosSembrados base, String codigo) {
        return base.leer(
                        "SELECT i.public_id FROM insumo i JOIN base_insumos b ON b.id = i.base_id WHERE b.public_id = '"
                                + TULCAN + "' AND i.codigo = '" + codigo + "'")
                .getFirst();
    }
}
