package ec.uce.propuestas.plantilla.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import ec.uce.propuestas.insumo.entity.Insumo;
import ec.uce.propuestas.plantilla.service.ReferenciaInsumo;
import java.math.BigDecimal;

/**
 * Plan 04 (P-26) — Advertencia reportada al cargar una plantilla, una por insumo aunque se repita en
 * muchas filas (plan 053). Forma:
 * <pre>
 * { "insumoCodigo": "MO-099", "motivo": "no-existe-en-base-proyecto", "mensaje": "..." }
 * </pre>
 * El {@code insumoCodigo} viene del snapshot JSONB; {@code motivo} es el
 * código de máquina del catálogo; {@code mensaje} es una guía accionable
 * para el usuario (Plan 04 §9 — "completar el precio o agregar el insumo").
 *
 * <p>Tres motivos. Con dos la fila queda sin precio: el insumo no existe en ninguna base visible, o su código
 * existe pero es de otro. Con el tercero sí tiene precio: el código era de otro insumo del proyecto y se usó
 * el de la plantilla con un código derivado.
 *
 * <p>{@link JsonInclude#NON_NULL} omite campos nulos para que las advertencias
 * tengan una forma estable en todas las rutas donde aparecen (lista, detalle,
 * creación desde plantilla).
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record AdvertenciaPlantillaResponse(String insumoCodigo, String motivo, String mensaje) {

    public static final String MOTIVO_NO_EXISTE = "no-existe-en-base-proyecto";
    public static final String MOTIVO_OTRO_INSUMO = "codigo-de-otro-insumo";
    public static final String MOTIVO_CODIGO_DERIVADO = "insumo-con-codigo-derivado";

    public static final String MENSAJE_NO_EXISTE =
            "Completar el precio o agregar el insumo correspondiente en la base del proyecto";

    public static AdvertenciaPlantillaResponse noExiste(String insumoCodigo) {
        return new AdvertenciaPlantillaResponse(insumoCodigo, MOTIVO_NO_EXISTE, MENSAJE_NO_EXISTE);
    }

    public static AdvertenciaPlantillaResponse otroInsumo(ReferenciaInsumo buscado, Insumo encontrado) {
        String mensaje =
                "La plantilla usa «%s» (%s), pero ese código es de «%s» (%s). Elegir el insumo en la fila o completar su precio"
                        .formatted(buscado.descripcion(), buscado.unidad(), encontrado.descripcion, encontrado.unidad);
        return new AdvertenciaPlantillaResponse(buscado.codigo(), MOTIVO_OTRO_INSUMO, mensaje);
    }

    /**
     * @param delProyecto el insumo que ya tenía ese código
     * @param usado       el de la plantilla, con el código que recibió
     */
    public static AdvertenciaPlantillaResponse codigoDerivado(String codigo, Insumo delProyecto, Insumo usado) {
        BigDecimal precio = usado.precioUnitario.stripTrailingZeros();
        String mensaje = "En el proyecto ese código es de «%s» (%s). Se usó «%s» (%s), a %s, con el código %s"
                .formatted(
                        delProyecto.descripcion,
                        delProyecto.unidad,
                        usado.descripcion,
                        usado.unidad,
                        precio.setScale(Math.max(2, precio.scale())).toPlainString(),
                        usado.codigo);
        return new AdvertenciaPlantillaResponse(codigo, MOTIVO_CODIGO_DERIVADO, mensaje);
    }
}
