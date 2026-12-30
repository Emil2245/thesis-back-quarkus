package ec.uce.propuestas.insumo.dto;

import ec.uce.propuestas.common.ReglaPrecio;
import ec.uce.propuestas.insumo.entity.TipoInsumo;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;

/**
 * Sin {@code codigo} o sin {@code tipo}, ese dato no cambia (plan 066). El precio
 * llega con hasta 6 decimales porque puede ser el importado sin cambios;
 * {@link ReglaPrecio#validarDecimales} limita a 2 los nuevos.
 */
public record InsumoEditarRequest(
        @Size(max = 50) @Pattern(regexp = "(?s).*\\S.*", message = "{jakarta.validation.constraints.NotBlank.message}")
        String codigo,

        TipoInsumo tipo,
        @NotBlank String descripcion,
        @Size(max = 10) String unidad,

        @NotNull
        @DecimalMin(value = "0.000001")
        @Digits(
                integer = ReglaPrecio.ENTEROS,
                fraction = ReglaPrecio.DECIMALES_GUARDADOS,
                message = ReglaPrecio.MENSAJE_DIGITOS)
        BigDecimal precioUnitario) {

    /** Sin espacios alrededor, como lo lee un CSV: con ellos no encontraría el insumo. */
    public InsumoEditarRequest {
        if (codigo != null) codigo = codigo.trim();
    }

    /** Conserva el código y el tipo, como la importación de un CSV. */
    public InsumoEditarRequest(String descripcion, String unidad, BigDecimal precioUnitario) {
        this(null, null, descripcion, unidad, precioUnitario);
    }
}
