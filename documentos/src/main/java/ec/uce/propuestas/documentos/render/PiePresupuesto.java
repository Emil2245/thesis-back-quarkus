package ec.uce.propuestas.documentos.render;

import ec.uce.propuestas.documentos.contract.DocumentProjectionV1.Capitulo;
import ec.uce.propuestas.documentos.contract.DocumentProjectionV1.Rubro;
import java.math.BigDecimal;
import java.util.List;
import java.util.stream.Stream;

/** Lo que el presupuesto dice igual en Excel y en PDF. */
final class PiePresupuesto {
    /** Columna de la tabla 1.5 del modelo del SERCOP de 2026. */
    static final String PESO_RELATIVO = "Peso relativo (%)";

    private PiePresupuesto() {}

    /** Suma de los pesos que envió Core; {@code null} si falta alguno (contrato anterior al plan 067). */
    static BigDecimal pesoTotal(List<Capitulo> capitulos) {
        var pesos = capitulos.stream()
                .flatMap(PiePresupuesto::rubros)
                .map(Rubro::pesoRelativo)
                .toList();
        return pesos.isEmpty() || pesos.contains(null) ? null : pesos.stream().reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private static Stream<Rubro> rubros(Capitulo capitulo) {
        return Stream.concat(
                capitulo.rubros().stream(), capitulo.hijos().stream().flatMap(PiePresupuesto::rubros));
    }
}
