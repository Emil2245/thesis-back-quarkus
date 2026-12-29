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
 * <p>Cuatro motivos. Con dos la fila queda sin precio: el insumo no existe en ninguna base visible, o además su
 * código es de otro insumo del proyecto. Con los otros sí tiene precio: el código era de otro insumo del proyecto y
 * se usó el de la plantilla con un código derivado; o el proyecto ya tenía el insumo a otro precio, y se mantiene el
 * suyo (plan 062). Solo este último trae los campos que siguen a {@code mensaje}.
 *
 * <p>{@link JsonInclude#NON_NULL} omite campos nulos para que las advertencias
 * tengan una forma estable en todas las rutas donde aparecen (lista, detalle,
 * creación desde plantilla).
 *
 * @param codigoProyecto   código del insumo en el proyecto; puede no ser el de la plantilla
 * @param precioProyecto   el que se usa
 * @param precioReferencia el de la base de la que se habría copiado
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record AdvertenciaPlantillaResponse(
        String insumoCodigo,
        String motivo,
        String mensaje,
        String insumoDescripcion,
        String insumoUnidad,
        String codigoProyecto,
        BigDecimal precioProyecto,
        BigDecimal precioReferencia) {

    public static final String MOTIVO_NO_EXISTE = "no-existe-en-base-proyecto";
    public static final String MOTIVO_OTRO_INSUMO = "codigo-de-otro-insumo";
    public static final String MOTIVO_CODIGO_DERIVADO = "insumo-con-codigo-derivado";
    public static final String MOTIVO_OTRO_PRECIO = "insumo-con-otro-precio";

    public static final String MENSAJE_NO_EXISTE = "Completa el precio o agrega el insumo en la base del proyecto";

    private AdvertenciaPlantillaResponse(String insumoCodigo, String motivo, String mensaje) {
        this(insumoCodigo, motivo, mensaje, null, null, null, null, null);
    }

    public static AdvertenciaPlantillaResponse noExiste(String insumoCodigo) {
        return new AdvertenciaPlantillaResponse(insumoCodigo, MOTIVO_NO_EXISTE, MENSAJE_NO_EXISTE);
    }

    /** Ni el proyecto ni ninguna base a la vista tienen el insumo, quizá porque se borró o se archivó su base. */
    public static AdvertenciaPlantillaResponse noDisponible(ReferenciaInsumo buscado) {
        String mensaje =
                "«%s» (%s) no está disponible en la base de insumos. Elige otro insumo en la fila o completa su precio"
                        .formatted(buscado.descripcion(), buscado.unidad());
        return new AdvertenciaPlantillaResponse(buscado.codigo(), MOTIVO_NO_EXISTE, mensaje);
    }

    /** @param encontrado el insumo del proyecto que tiene ese código */
    public static AdvertenciaPlantillaResponse otroInsumo(ReferenciaInsumo buscado, Insumo encontrado) {
        String mensaje =
                "La plantilla usa «%s» (%s), pero en tu proyecto ese código es de «%s» (%s). Elige el insumo en la fila o completa su precio"
                        .formatted(buscado.descripcion(), buscado.unidad(), encontrado.descripcion, encontrado.unidad);
        return new AdvertenciaPlantillaResponse(buscado.codigo(), MOTIVO_OTRO_INSUMO, mensaje);
    }

    /**
     * @param delProyecto el insumo que ya tenía ese código
     * @param usado       el de la plantilla, con el código que recibió
     */
    public static AdvertenciaPlantillaResponse codigoDerivado(String codigo, Insumo delProyecto, Insumo usado) {
        String mensaje = "«%s» (%s), a %s, está en tu proyecto con el código %s, porque %s es de «%s» (%s)"
                .formatted(
                        usado.descripcion,
                        usado.unidad,
                        importe(usado.precioUnitario),
                        usado.codigo,
                        codigo,
                        delProyecto.descripcion,
                        delProyecto.unidad);
        return new AdvertenciaPlantillaResponse(codigo, MOTIVO_CODIGO_DERIVADO, mensaje);
    }

    /**
     * @param codigo el de la plantilla
     * @param usado  el insumo del proyecto
     * @param deFuera el mismo insumo en la base de la que se habría copiado
     */
    public static AdvertenciaPlantillaResponse otroPrecio(String codigo, Insumo usado, Insumo deFuera) {
        // No dice que ya estaba: pudo traerlo otra plantilla del mismo lote.
        String mensaje = "En tu proyecto, «%s» (%s) cuesta %s y se usa ese precio. En la base de insumos cuesta %s"
                .formatted(
                        usado.descripcion,
                        usado.unidad,
                        importe(usado.precioUnitario),
                        importe(deFuera.precioUnitario));
        return new AdvertenciaPlantillaResponse(
                codigo,
                MOTIVO_OTRO_PRECIO,
                mensaje,
                usado.descripcion,
                usado.unidad,
                usado.codigo,
                usado.precioUnitario,
                deFuera.precioUnitario);
    }

    /** Dos decimales, o más si los tiene. */
    private static String importe(BigDecimal precio) {
        BigDecimal exacto = precio.stripTrailingZeros();
        return exacto.setScale(Math.max(2, exacto.scale())).toPlainString();
    }
}
