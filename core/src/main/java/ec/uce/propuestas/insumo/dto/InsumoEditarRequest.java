package ec.uce.propuestas.insumo.dto;

import ec.uce.propuestas.common.ReglaPrecio;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;

/**
 * Código y tipo son inmutables en la edición (clave de upsert D-06). El precio
 * llega con hasta 6 decimales porque puede ser el importado sin cambios;
 * {@link ReglaPrecio#validarDecimales} limita a 2 los nuevos.
 */
public record InsumoEditarRequest(
        @NotBlank String descripcion,
        @Size(max = 10) String unidad,

        @NotNull
        @DecimalMin(value = "0.000001")
        @Digits(
                integer = ReglaPrecio.ENTEROS,
                fraction = ReglaPrecio.DECIMALES_GUARDADOS,
                message = ReglaPrecio.MENSAJE_DIGITOS)
        BigDecimal precioUnitario) {}
