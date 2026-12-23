package ec.uce.propuestas.plantilla.service;

import java.math.BigDecimal;

/** Una fila de APU tal como la guardan las plantillas, de APU o de proyecto. */
interface FilaDePlantilla {

    String seccionTipo();

    boolean esHerramientaMenor();

    /** Solo en la fila de herramienta menor; nulo si el APU hereda el porcentaje del proyecto. */
    BigDecimal porcentajeHerramientaMenor();

    ReferenciaInsumo insumo();

    BigDecimal cantidad();

    BigDecimal rendimiento();
}
