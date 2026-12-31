package ec.uce.propuestas.motor;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.math.BigDecimal;
import java.util.*;

/**
 * Carga los casos de referencia del motor (plan 046).
 *
 * <ul>
 *   <li>{@link #APUS_PUBLICADOS}: los 309 APU del Excel que publicó la entidad en el proceso
 *       COTO-CSB-TU-2025-001, con sus datos de entrada y todas sus cifras impresas. Lo genera
 *       {@code thesis-docs/scripts/extrae_apu_publicados.py}.</li>
 *   <li>{@link #PRESUPUESTO}: los 298 rubros con su jerarquía. Códigos, cantidades y precios
 *       unitarios coinciden con el presupuesto firmado del mismo proceso.</li>
 * </ul>
 */
final class Fixtures {

    static final String APUS_PUBLICADOS = "apus-publicados-coto-csb-tu-2025-001.json";
    static final String PRESUPUESTO = "presupuesto-apus-cetro-medico-tulcan.json";

    /** Dos rubros llevan en el presupuesto un código distinto del de su hoja de APU. */
    private static final Map<String, String> HOJA_POR_CODIGO = Map.of("500BFU", "500CND", "500BFV", "500CNE");

    private static final ObjectMapper M = new ObjectMapper();

    static JsonNode loadJson(String name) throws IOException {
        try (var in = Fixtures.class.getResourceAsStream("/motor/fixtures/" + name)) {
            if (in == null) throw new FileNotFoundException(name);
            return M.readTree(in);
        }
    }

    /**
     * Find an APU node by its codigo in a top-level array.
     */
    static JsonNode findByCodigo(JsonNode apusArray, String codigo) {
        for (JsonNode node : apusArray) {
            JsonNode cod = node.get("codigo");
            if (cod != null && !cod.isNull() && codigo.equals(cod.asText())) {
                return node;
            }
        }
        throw new NoSuchElementException("APU not found: " + codigo);
    }

    static ApuSnapshot apuPublicado(JsonNode apu) {
        List<FilaSnapshot> filas = new ArrayList<>();
        for (JsonNode seccion : apu.get("secciones")) {
            SeccionTipo tipo = SeccionTipo.valueOf(seccion.get("tipo").asText());
            for (JsonNode linea : seccion.get("lineas")) {
                filas.add(
                        linea.has("esHerramientaMenor")
                                ? new FilaSnapshot(tipo, true, null, null, null, null)
                                : new FilaSnapshot(
                                        tipo,
                                        false,
                                        bigDecimalOrNull(linea, "cantidad"),
                                        bigDecimalOrNull(linea, "rendimiento"),
                                        bigDecimalOrNull(linea, "tarifa"),
                                        null));
            }
        }
        return new ApuSnapshot(
                apu.get("codigo").asText(),
                bigDecimalOrNull(apu, "porcentajeIndirecto"),
                bigDecimalOrNull(apu, "porcentajeHerramientaMenor"),
                filas);
    }

    /** Presupuesto completo: cada rubro con el APU publicado que le corresponde, sin sustitutos. */
    static VersionSnapshot versionPublicada(ParametrosCalculo params) throws IOException {
        Map<String, JsonNode> porCodigo = new LinkedHashMap<>();
        for (JsonNode apu : loadJson(APUS_PUBLICADOS))
            porCodigo.put(apu.get("codigo").asText(), apu);
        HOJA_POR_CODIGO.forEach((codigo, hoja) -> porCodigo.put(codigo, porCodigo.get(hoja)));
        return new VersionSnapshot(params, buildHierarchy(loadJson(PRESUPUESTO), porCodigo), null);
    }

    /**
     * Reconstruct the chapter/rubro hierarchy from the flat presupuesto array.
     * Uses a stack to track the current chapter at each depth level.
     */
    private static List<CapituloSnapshot> buildHierarchy(JsonNode presupuestoArray, Map<String, JsonNode> apuByCode) {
        List<CapituloSnapshot> roots = new ArrayList<>();
        Deque<CapituloBuilder> stack = new ArrayDeque<>();

        for (JsonNode row : presupuestoArray) {
            String kind = row.get("kind").asText();
            int depth = row.get("depth").asInt();
            String item = row.get("item").asText();
            String descripcion =
                    row.has("descripcion") && !row.get("descripcion").isNull()
                            ? row.get("descripcion").asText()
                            : "";

            if ("capitulo".equals(kind) || "subcapitulo".equals(kind)) {
                // Pop builders deeper than this depth
                while (!stack.isEmpty() && stack.peek().depth >= depth) {
                    CapituloBuilder finished = stack.pop();
                    CapituloSnapshot built = finished.build();
                    if (stack.isEmpty()) {
                        roots.add(built);
                    } else {
                        stack.peek().subcapitulos.add(built);
                    }
                }
                stack.push(new CapituloBuilder(item, descripcion, depth));
            } else if ("rubro".equals(kind)) {
                JsonNode codigoNode = row.get("codigo");
                if (codigoNode == null || codigoNode.isNull()) continue;
                String codigo = codigoNode.asText();

                BigDecimal cantidad = bigDecimalOrNull(row, "cantidad");
                if (cantidad == null) continue;

                JsonNode apuNode = apuByCode.get(codigo);
                if (apuNode == null) throw new NoSuchElementException("Rubro sin APU publicado: " + codigo);
                RubroSnapshot rubro = new RubroSnapshot(codigo, cantidad, apuPublicado(apuNode));
                if (!stack.isEmpty()) {
                    stack.peek().rubros.add(rubro);
                }
            }
        }

        // Drain remaining builders
        while (!stack.isEmpty()) {
            CapituloBuilder finished = stack.pop();
            CapituloSnapshot built = finished.build();
            if (stack.isEmpty()) {
                roots.add(built);
            } else {
                stack.peek().subcapitulos.add(built);
            }
        }

        // Reverse roots since we used a LIFO stack
        Collections.reverse(roots);
        return roots;
    }

    static BigDecimal bigDecimalOrNull(JsonNode node, String field) {
        if (!node.has(field)) return null;
        JsonNode n = node.get(field);
        if (n.isNull()) return null;
        if (n.isTextual()) {
            String text = n.asText().trim();
            if (text.isEmpty()) return null;
            return new BigDecimal(text);
        }
        if (n.isNumber()) {
            return new BigDecimal(n.asText());
        }
        return null;
    }

    /** Mutable builder for constructing a CapituloSnapshot from a flat list. */
    static final class CapituloBuilder {
        final String item;
        final String descripcion;
        final int depth;
        final List<CapituloSnapshot> subcapitulos = new ArrayList<>();
        final List<RubroSnapshot> rubros = new ArrayList<>();

        CapituloBuilder(String item, String descripcion, int depth) {
            this.item = item;
            this.descripcion = descripcion;
            this.depth = depth;
        }

        CapituloSnapshot build() {
            // Reverse subcapitulos because we added them in LIFO order from the stack
            List<CapituloSnapshot> orderedSubs = new ArrayList<>(subcapitulos);
            Collections.reverse(orderedSubs);
            return new CapituloSnapshot(item, descripcion, depth, orderedSubs, rubros);
        }
    }
}
