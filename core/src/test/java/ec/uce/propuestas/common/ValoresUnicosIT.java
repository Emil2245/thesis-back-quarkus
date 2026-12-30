package ec.uce.propuestas.common;

import static org.hamcrest.Matchers.equalTo;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import ec.uce.propuestas.support.ObraApi;
import ec.uce.propuestas.usuario.auth.RecordingEnviadorCorreo;
import io.quarkus.test.junit.QuarkusTest;
import io.restassured.response.Response;
import jakarta.inject.Inject;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;

/** H-17 — repetir un valor único es un 400 o, si dos operaciones se cruzan, un 409; nunca un 500. */
@QuarkusTest
class ValoresUnicosIT {

    @Inject
    RecordingEnviadorCorreo mailbox;

    @Test
    void editar_un_firmante_con_el_rol_y_orden_de_otro_es_un_400() {
        ObraApi obra = ObraApi.nueva(mailbox, "unico-" + UUID.randomUUID() + "@ex.com");
        firmante(obra, null, 1).then().statusCode(201);
        String segundo =
                firmante(obra, null, 2).then().statusCode(201).extract().path("id");

        firmante(obra, segundo, 1)
                .then()
                .statusCode(400)
                .body("codigo", equalTo("validacion"))
                .body("mensaje", equalTo("Ya existe un firmante con ese rol y orden"));
        // Guardar sin cambiar el rol ni el orden sigue valiendo.
        firmante(obra, segundo, 2).then().statusCode(200);
        firmante(obra, segundo, 3).then().statusCode(200).body("orden", equalTo(3));
    }

    @Test
    void crear_el_mismo_insumo_a_la_vez_da_un_201_y_los_demas_400_o_409() throws Exception {
        ObraApi obra = ObraApi.nueva(mailbox, "unico-" + UUID.randomUUID() + "@ex.com");
        obra.insumo("PRIMERO", "MATERIAL", "1.00");
        boolean huboCruce = false;
        for (int ronda = 0; ronda < 10; ronda++) {
            String codigo = "RACE-" + ronda;
            var salida = new CountDownLatch(1);
            List<Future<Response>> peticiones = new ArrayList<>();
            try (var hilos = Executors.newFixedThreadPool(4)) {
                for (int i = 0; i < 4; i++) {
                    peticiones.add(hilos.submit(() -> {
                        salida.await();
                        return obra.req()
                                .body(Map.of(
                                        "codigo", codigo,
                                        "tipo", "MATERIAL",
                                        "descripcion", "Cemento",
                                        "unidad", "kg",
                                        "precioUnitario", "1.00"))
                                .post("/api/v1/proyectos/" + obra.proyectoId + "/insumos");
                    }));
                }
                salida.countDown();
            }
            int creados = 0;
            for (var peticion : peticiones) {
                Response r = peticion.get();
                if (r.statusCode() == 201) creados++;
                else if (r.statusCode() == 409) {
                    huboCruce = true;
                    assertEquals("operacion-simultanea", r.path("codigo"));
                } else assertEquals(400, r.statusCode(), r.asString());
            }
            assertEquals(1, creados);
        }
        assertTrue(huboCruce, "ninguna ronda se cruzó: la prueba no comprobó nada");
    }

    private static Response firmante(ObraApi obra, String id, int orden) {
        var peticion = obra.req().body(Map.of("nombre", "Ana", "cargo", "Ing.", "rol", "CONSOLIDADO", "orden", orden));
        String ruta = "/api/v1/proyectos/" + obra.proyectoId + "/firmantes";
        return id == null ? peticion.post(ruta) : peticion.put(ruta + "/" + id);
    }
}
