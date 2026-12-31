package ec.uce.propuestas.motor;

import java.math.RoundingMode;

/**
 * Catálogo de reglas observadas en documentos publicados (plan 048). El proyecto guarda los siete
 * puntos, no el nombre: el perfil se deduce con {@link #de}, así no pueden contradecirse. El modo de
 * empate se elige aparte y no cambia el perfil.
 */
public enum PerfilRedondeo {
    CADA_COSTO_A_2("Cada costo a 2", new ReglaRedondeo(null, 2, null, null, 2, 2, null)),
    COSTO_HORA_Y_CADA_COSTO_A_2("Costo hora y cada costo a 2", new ReglaRedondeo(2, 2, null, null, 2, 2, 2)),
    FILAS_A_4("Filas a 4", new ReglaRedondeo(null, 4, null, 2, 2, 2, null)),
    SOLO_PRECIO_FINAL("Solo el precio final", new ReglaRedondeo(null, null, null, null, null, 2, null)),
    ESCALONADO_4_3_2("Escalonado 4-3-2", new ReglaRedondeo(null, null, 4, 3, 3, 2, null)),
    PRECIO_A_5("Precio a 5 decimales", new ReglaRedondeo(null, 2, null, null, null, 5, null));

    /** Regla del plan 046, con la que cierran los APU publicados de Tulcán. */
    public static final PerfilRedondeo POR_DEFECTO = CADA_COSTO_A_2;

    /** Código que recibe una regla que no está en el catálogo. */
    public static final String PERSONALIZADO = "PERSONALIZADO";

    private final String nombre;
    private final ReglaRedondeo regla;

    PerfilRedondeo(String nombre, ReglaRedondeo regla) {
        this.nombre = nombre;
        this.regla = regla;
    }

    public String nombre() {
        return nombre;
    }

    public ReglaRedondeo regla() {
        return regla;
    }

    /** Código del perfil con esos siete puntos, o {@link #PERSONALIZADO}. */
    public static String de(ReglaRedondeo regla) {
        ReglaRedondeo puntos = regla.conEmpates(RoundingMode.HALF_UP);
        for (PerfilRedondeo perfil : values()) {
            if (perfil.regla.equals(puntos)) return perfil.name();
        }
        return PERSONALIZADO;
    }
}
