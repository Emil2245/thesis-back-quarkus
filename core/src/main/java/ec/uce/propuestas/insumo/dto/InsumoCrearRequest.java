package ec.uce.propuestas.insumo.dto;

import ec.uce.propuestas.common.ReglaPrecio;
import ec.uce.propuestas.insumo.entity.TipoInsumo;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;

public record InsumoCrearRequest(
        @NotBlank @Size(max = 50) String codigo,
        @NotNull TipoInsumo tipo,
        @NotBlank String descripcion,
        @Size(max = 10) String unidad,

        @NotNull
        @DecimalMin(value = "0.000001")
        @Digits(integer = ReglaPrecio.ENTEROS, fraction = ReglaPrecio.DECIMALES, message = ReglaPrecio.MENSAJE_DIGITOS)
        BigDecimal precioUnitario) {

    /**
     * El código, sin espacios alrededor, como lo lee un CSV. Los ceros a la derecha no son decimales: «4.280000»,
     * como lo devuelve la API, vale 4.28.
     */
    public InsumoCrearRequest {
        if (codigo != null) codigo = codigo.trim();
        if (precioUnitario != null
                && precioUnitario.scale() > ReglaPrecio.DECIMALES
                && precioUnitario.stripTrailingZeros().scale() <= ReglaPrecio.DECIMALES) {
            precioUnitario = precioUnitario.setScale(ReglaPrecio.DECIMALES);
        }
    }
}
