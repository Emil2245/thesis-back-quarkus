package ec.uce.propuestas.common.config;

import ec.uce.propuestas.motor.PerfilRedondeo;
import ec.uce.propuestas.motor.ReglaRedondeo;

/** Perfil del catálogo de redondeo (plan 048), con la regla lista para enviarla al proyecto. */
public record PerfilRedondeoResponse(String codigo, String nombre, boolean porDefecto, ReglaRedondeo reglaRedondeo) {

    static PerfilRedondeoResponse from(PerfilRedondeo perfil) {
        return new PerfilRedondeoResponse(
                perfil.name(), perfil.nombre(), perfil == PerfilRedondeo.POR_DEFECTO, perfil.regla());
    }
}
