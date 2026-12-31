package ec.uce.propuestas.motor;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.zip.GZIPInputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Plan 048 — el motor frente a diez documentos publicados, cada uno con su perfil de redondeo y su
 * modo de empate. Datos y valores esperados: copia de
 * {@code thesis-docs/plan/domain/_artifacts/comparacion-redondeo-2026-12/}, medidos allí con un
 * programa que no usa el motor.
 *
 * <p>Se comprueba la lista exacta de APU que no coinciden, con el precio que calcula el motor. Los
 * fallos conocidos están en {@code esperado.json}: 12 de la oferta de Quinindé y el APU 1 de los dos
 * documentos pequeños de la UPEC. La prueba falla si aparece otro y también si uno se corrige: en
 * ese caso hay que averiguar por qué antes de tocar {@code esperado.json}.
 */
class ComparacionPublicadosTest {

    private static final String CARPETA = "/motor/comparacion-redondeo/";
    private static final ObjectMapper JSON = new ObjectMapper();

    @ParameterizedTest(name = "{0}")
    @ValueSource(
            strings = {
                "daule-2025-01",
                "daule-2025-02",
                "daule-2025-03",
                "quero",
                "quininde-referencial",
                "quininde-oferta",
                "epmmop-atucucho",
                "upec-pequeno-referencia",
                "upec-pequeno-oferta",
                "upec-grande"
            })
    void el_motor_reproduce_el_documento_publicado(String caso) throws IOException {
        JsonNode datos = datos(caso);
        JsonNode esperado = esperado().get("casos").get(caso);
        ReglaRedondeo regla = PerfilRedondeo.valueOf(esperado.get("perfil").asText())
                .regla()
                .conEmpates(RoundingMode.valueOf(esperado.get("modo").asText()));
        // Cada APU trae sus porcentajes: los del proyecto no intervienen.
        ParametrosCalculo parametros = new ParametrosCalculo(BigDecimal.ZERO, BigDecimal.ZERO, regla);

        Map<String, ApuSnapshot> apus = new HashMap<>();
        List<String> fallan = new ArrayList<>();
        int aciertos = 0;
        for (JsonNode apu : datos.get("apus")) {
            ApuSnapshot snapshot = apu(apu);
            apus.put(snapshot.codigo(), snapshot);
            BigDecimal publicado = decimal(apu, "precio_publicado");
            BigDecimal calculado = Motor.calcularApu(snapshot, parametros).precioUnitario();
            if (calculado.compareTo(publicado) == 0) {
                aciertos++;
            } else {
                fallan.add(fallo(snapshot.codigo(), publicado, calculado));
            }
        }

        List<String> fallosConocidos = new ArrayList<>();
        for (JsonNode f : esperado.get("fallan")) {
            fallosConocidos.add(fallo(f.get("codigo").asText(), decimal(f, "publicado"), decimal(f, "calculado")));
        }
        int aciertosMedidos = aciertos;
        assertAll(
                caso,
                () -> assertEquals(
                        esperado.get("apus").asInt(), datos.get("apus").size(), "APU comparados"),
                () -> assertEquals(fallosConocidos, fallan, "APU que no coinciden"),
                () -> assertEquals(esperado.get("aciertos").asInt(), aciertosMedidos, "aciertos"),
                () -> comprobarTotal(datos, esperado, apus, parametros));
    }

    /** El catálogo de perfiles del motor es el mismo con el que se midió {@code esperado.json}. */
    @Test
    void los_perfiles_medidos_son_los_del_motor() throws IOException {
        JsonNode perfiles = esperado().get("perfiles");
        assertEquals(PerfilRedondeo.values().length, perfiles.size());
        for (PerfilRedondeo perfil : PerfilRedondeo.values()) {
            JsonNode p = perfiles.get(perfil.name());
            assertNotNull(p, perfil.name());
            assertEquals(
                    new ReglaRedondeo(
                            entero(p, "costoHora"),
                            entero(p, "costoFila"),
                            entero(p, "subtotales"),
                            entero(p, "costoDirecto"),
                            entero(p, "costoIndirecto"),
                            entero(p, "precioUnitario"),
                            entero(p, "renglon")),
                    perfil.regla(),
                    perfil.name());
        }
    }

    /** Ningún caso de {@code esperado.json} se queda sin comprobar. */
    @Test
    void todos_los_casos_medidos_estan_en_la_prueba() throws Exception {
        var origen = ComparacionPublicadosTest.class
                .getDeclaredMethod("el_motor_reproduce_el_documento_publicado", String.class)
                .getAnnotation(ValueSource.class);
        var medidos = new TreeSet<String>();
        for (Iterator<String> it = esperado().get("casos").fieldNames(); it.hasNext(); ) medidos.add(it.next());
        assertEquals(medidos, new TreeSet<>(List.of(origen.strings())));
    }

    private static void comprobarTotal(
            JsonNode datos, JsonNode esperado, Map<String, ApuSnapshot> apus, ParametrosCalculo parametros) {
        if (!esperado.has("total_con_renglon_a_6")) {
            return; // el referencial de Quinindé no publica presupuesto
        }
        // Un APU excluido no tiene sus filas completas: entra como una sola fila con el precio publicado.
        for (JsonNode x : datos.get("apus_excluidos")) {
            String codigo = x.get("codigo").asText();
            FilaSnapshot fila = new FilaSnapshot(
                    SeccionTipo.MATERIAL, false, BigDecimal.ONE, null, decimal(x, "precio_publicado"), null);
            apus.put(codigo, new ApuSnapshot(codigo, BigDecimal.ZERO, BigDecimal.ZERO, List.of(fila)));
        }
        List<RubroSnapshot> rubros = new ArrayList<>();
        for (JsonNode r : datos.get("renglones")) {
            ApuSnapshot apu = apus.get(r.get("apu").asText());
            assertNotNull(apu, () -> "renglón sin APU: " + r);
            rubros.add(new RubroSnapshot("r" + rubros.size(), decimal(r, "cantidad"), apu));
        }
        VersionCalculada version = Motor.consolidar(new VersionSnapshot(
                parametros, List.of(new CapituloSnapshot("1", "Presupuesto", 1, List.of(), rubros)), null));
        assertEquals(
                texto(decimal(esperado, "total_con_renglon_a_6")), texto(version.totalGeneral()), "total calculado");
    }

    private static ApuSnapshot apu(JsonNode apu) {
        List<FilaSnapshot> filas = new ArrayList<>();
        for (JsonNode f : apu.get("filas")) {
            SeccionTipo seccion = SeccionTipo.valueOf(f.get("seccion").asText());
            filas.add(
                    f.path("herramienta_menor").asBoolean()
                            ? new FilaSnapshot(seccion, true, null, null, null, null)
                            : new FilaSnapshot(
                                    seccion,
                                    false,
                                    decimal(f, "cantidad"),
                                    f.has("rendimiento") ? decimal(f, "rendimiento") : null,
                                    decimal(f, "precio"),
                                    null));
        }
        return new ApuSnapshot(
                apu.get("codigo").asText(),
                decimal(apu, "porcentaje_indirecto"),
                decimal(apu, "porcentaje_herramienta_menor"),
                filas);
    }

    private static JsonNode datos(String caso) throws IOException {
        try (var in = ComparacionPublicadosTest.class.getResourceAsStream(CARPETA + caso + ".json.gz")) {
            assertNotNull(in, caso);
            return JSON.readTree(new GZIPInputStream(in));
        }
    }

    private static JsonNode esperado() throws IOException {
        try (var in = ComparacionPublicadosTest.class.getResourceAsStream(CARPETA + "esperado.json")) {
            return JSON.readTree(in);
        }
    }

    private static String fallo(String codigo, BigDecimal publicado, BigDecimal calculado) {
        return codigo + ": publicado " + texto(publicado) + ", calculado " + texto(calculado);
    }

    private static BigDecimal decimal(JsonNode nodo, String campo) {
        return new BigDecimal(nodo.get(campo).asText());
    }

    private static Integer entero(JsonNode nodo, String campo) {
        return nodo.get(campo).isNull() ? null : nodo.get(campo).asInt();
    }

    private static String texto(BigDecimal valor) {
        return valor.stripTrailingZeros().toPlainString();
    }
}
