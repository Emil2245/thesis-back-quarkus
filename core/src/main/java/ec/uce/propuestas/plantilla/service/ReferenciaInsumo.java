package ec.uce.propuestas.plantilla.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import ec.uce.propuestas.apu.entity.ApuDetalle;
import ec.uce.propuestas.insumo.entity.Insumo;
import ec.uce.propuestas.insumo.entity.TipoInsumo;
import ec.uce.propuestas.insumo.service.IdentidadInsumo;
import java.util.Optional;

/**
 * Cómo nombra una plantilla el insumo de una fila (plan 053): código, descripción y unidad, sin precio.
 * Las plantillas anteriores solo traen el código; esas se resuelven por código y tipo.
 */
public record ReferenciaInsumo(String codigo, String descripcion, String unidad) {

    /**
     * Una fila pendiente no tiene insumo: su descripción hace de código, como antes del plan 053. La
     * unidad se guarda para no perderla, pero sin descripción aparte no se compara.
     */
    static ReferenciaInsumo de(ApuDetalle fila, Insumo insumo) {
        return insumo == null
                ? new ReferenciaInsumo(fila.descripcion, null, fila.unidad)
                : new ReferenciaInsumo(insumo.codigo, insumo.descripcion, insumo.unidad);
    }

    static ReferenciaInsumo leer(JsonNode fila) {
        return new ReferenciaInsumo(
                texto(fila, "insumoCodigo"), texto(fila, "insumoDescripcion"), texto(fila, "insumoUnidad"));
    }

    void escribir(ObjectNode fila) {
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

    private static String texto(JsonNode fila, String campo) {
        return fila.hasNonNull(campo) ? fila.get(campo).asText() : null;
    }
}
