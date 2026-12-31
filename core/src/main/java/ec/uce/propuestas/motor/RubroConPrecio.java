package ec.uce.propuestas.motor;

import java.math.BigDecimal;
import java.util.Objects;

/** A computed rubro with its unit and total price. */
public record RubroConPrecio(
        String codigo,
        BigDecimal cantidad,
        BigDecimal precioUnitario, // = apu.precioUnitario
        BigDecimal precioTotal // = cantidad × precioUnitario, con la regla del renglón (scale 6)
        ) {
    public RubroConPrecio {
        Objects.requireNonNull(codigo, "codigo must not be null");
    }
}
