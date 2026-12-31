package ec.uce.propuestas.documentos.render;

/** Renglones del pie del formulario 1.8, en el orden del pliego. */
final class PieCronograma {
    static final String AVANCE_PARCIAL = "AVANCE PARCIAL EN %";
    static final String INVERSION_ACUMULADA = "INVERSIÓN ACUMULADA";
    static final String AVANCE_ACUMULADO = "AVANCE ACUMULADO EN %";
    /** Los cronogramas publicados imprimen los porcentajes con 2 decimales. */
    static final int DECIMALES_AVANCE = 2;

    private PieCronograma() {}

    static String inversion(String unidadTiempo) {
        return "SEMANA".equalsIgnoreCase(unidadTiempo) ? "INVERSIÓN SEMANAL" : "INVERSIÓN MENSUAL";
    }
}
