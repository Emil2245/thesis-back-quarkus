package ec.uce.propuestas.insumo.dto;

/** Precio que usa una fila de APU cuando el proyecto ya tiene ese mismo insumo con otro precio. */
public enum UsarPrecio {
    /** El que ya tiene el proyecto. */
    PROYECTO,
    /** El del insumo elegido, solo en esa fila. */
    ELEGIDO
}
