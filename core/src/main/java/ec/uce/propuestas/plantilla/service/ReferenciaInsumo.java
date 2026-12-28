package ec.uce.propuestas.plantilla.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import ec.uce.propuestas.apu.entity.ApuDetalle;
import ec.uce.propuestas.insumo.entity.Insumo;
import ec.uce.propuestas.insumo.entity.TipoInsumo;
import ec.uce.propuestas.insumo.service.IdentidadInsumo;
import java.util.Optional;
import java.util.UUID;

/**
 * Cómo nombra una plantilla el insumo de una fila (plan 053): código, descripción y unidad, sin precio.
 * Las plantillas anteriores solo traen el código; esas se resuelven por código y tipo.
 *
 * @param centralId el insumo central que es o del que se copió (plan 062). Distingue a dos con el mismo código
 *     en bases distintas y sigue valiendo si se corrige su texto; nulo si no viene de ninguno
 */
public record ReferenciaInsumo(UUID centralId, String codigo, String descripcion, String unidad) {

    public ReferenciaInsumo(String codigo, String descripcion, String unidad) {
        this(null, codigo, descripcion, unidad);
    }

    /**
     * Una fila pendiente no tiene insumo: su descripción hace de código, como antes del plan 053. La
     * unidad se guarda para no perderla, pero sin descripción aparte no se compara.
     *
     * @param central el insumo central del que se copió, o nulo
     */
    static ReferenciaInsumo de(ApuDetalle fila, Insumo insumo, Insumo central) {
        return insumo == null
                ? new ReferenciaInsumo(fila.descripcion, null, fila.unidad)
                : new ReferenciaInsumo(
                        central == null ? null : central.publicId, insumo.codigo, insumo.descripcion, insumo.unidad);
    }

    static ReferenciaInsumo leer(JsonNode fila) {
        return new ReferenciaInsumo(
                uuid(texto(fila, "insumoCentralId")),
                texto(fila, "insumoCodigo"),
                texto(fila, "insumoDescripcion"),
                texto(fila, "insumoUnidad"));
    }

    void escribir(ObjectNode fila) {
        if (centralId != null) fila.put("insumoCentralId", centralId.toString());
        if (codigo != null) fila.put("insumoCodigo", codigo);
        if (descripcion != null) fila.put("insumoDescripcion", descripcion);
        if (unidad != null) fila.put("insumoUnidad", unidad);
    }

    /** Vacío si la plantilla no trae datos para comparar. */
    Optional<IdentidadInsumo> identidad(TipoInsumo tipo) {
        return descripcion == null || unidad == null
                ? Optional.empty()
                : Optional.of(new IdentidadInsumo(tipo, descripcion, unidad));
    }

    /** Uno mal escrito no cuenta: el insumo se busca por su texto. */
    private static UUID uuid(String texto) {
        try {
            return texto == null ? null : UUID.fromString(texto);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static String texto(JsonNode fila, String campo) {
        return fila.hasNonNull(campo) ? fila.get(campo).asText() : null;
    }
}
