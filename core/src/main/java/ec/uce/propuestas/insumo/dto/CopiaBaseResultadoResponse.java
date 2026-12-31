package ec.uce.propuestas.insumo.dto;

import java.util.List;

/**
 * @param copiados              cuántos insumos entraron en el proyecto
 * @param omitidos              códigos, en la base, de los que el proyecto ya tenía; se conserva el suyo
 * @param copiadosConOtroCodigo los que entraron con otro código, porque el suyo es de otro insumo del proyecto
 * @param omitidosConOtroCodigo los omitidos que el proyecto tiene con otro código
 */
public record CopiaBaseResultadoResponse(
        int copiados,
        List<String> omitidos,
        List<OtroCodigo> copiadosConOtroCodigo,
        List<OtroCodigo> omitidosConOtroCodigo) {

    /** @param descripcion la que tiene en el proyecto */
    public record OtroCodigo(String codigoBase, String codigoProyecto, String descripcion) {}
}
