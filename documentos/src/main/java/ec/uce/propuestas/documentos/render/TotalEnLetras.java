package ec.uce.propuestas.documentos.render;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.RoundingMode;

/**
 * El precio total de la oferta en números y en letras, como lo pide el modelo del SERCOP de 2026 (plan 067). Si los
 * dos difieren valen las letras, así que salen del mismo importe, redondeado una sola vez a 2 decimales.
 */
final class TotalEnLetras {
    private static final String DOLARES = "DÓLARES DE LOS ESTADOS UNIDOS DE AMÉRICA";
    private static final BigInteger CIEN = BigInteger.valueOf(100);
    private static final BigInteger MILLON = BigInteger.valueOf(1_000_000);

    private static final String[] HASTA_29 = {
        "",
        "UNO",
        "DOS",
        "TRES",
        "CUATRO",
        "CINCO",
        "SEIS",
        "SIETE",
        "OCHO",
        "NUEVE",
        "DIEZ",
        "ONCE",
        "DOCE",
        "TRECE",
        "CATORCE",
        "QUINCE",
        "DIECISÉIS",
        "DIECISIETE",
        "DIECIOCHO",
        "DIECINUEVE",
        "VEINTE",
        "VEINTIUNO",
        "VEINTIDÓS",
        "VEINTITRÉS",
        "VEINTICUATRO",
        "VEINTICINCO",
        "VEINTISÉIS",
        "VEINTISIETE",
        "VEINTIOCHO",
        "VEINTINUEVE"
    };
    private static final String[] DECENAS = {
        "", "", "", "TREINTA", "CUARENTA", "CINCUENTA", "SESENTA", "SETENTA", "OCHENTA", "NOVENTA"
    };
    private static final String[] CENTENAS = {
        "",
        "CIENTO",
        "DOSCIENTOS",
        "TRESCIENTOS",
        "CUATROCIENTOS",
        "QUINIENTOS",
        "SEISCIENTOS",
        "SETECIENTOS",
        "OCHOCIENTOS",
        "NOVECIENTOS"
    };
    /** Un grupo de seis cifras cada una; un importe guardado no pasa de los millones. */
    private static final String[] GRUPOS = {"", "MILL", "BILL", "TRILL"};

    private TotalEnLetras() {}

    /** La línea de la oferta, igual en Excel y en PDF. */
    static String linea(BigDecimal total, String moneda) {
        BigDecimal importe = total.setScale(2, RoundingMode.HALF_UP);
        return "PRECIO TOTAL DE LA OFERTA: " + importe.toPlainString() + ", sin IVA (" + letras(importe, moneda) + ")";
    }

    private static String letras(BigDecimal importe, String moneda) {
        BigInteger[] partes = importe.unscaledValue().divideAndRemainder(CIEN);
        String entero = entero(partes[0]);
        String centavos = " CON %02d/100".formatted(partes[1].intValue());
        String nombre =
                moneda == null || moneda.isBlank() || moneda.strip().equalsIgnoreCase("USD") ? DOLARES : moneda.strip();
        boolean millonesExactos = importe.signum() > 0
                && importe.remainder(new BigDecimal(MILLON)).signum() == 0;
        return millonesExactos ? entero + " DE " + nombre + centavos : entero + centavos + " " + nombre;
    }

    private static String entero(BigInteger n) {
        if (n.signum() == 0) return "CERO";
        String texto = "";
        for (int i = 0; n.signum() > 0; i++) {
            BigInteger[] partes = n.divideAndRemainder(MILLON);
            int grupo = partes[1].intValue();
            if (grupo > 0 && i == 0) texto = hastaMillon(grupo);
            else if (grupo > 0)
                texto = unir(
                        anteSustantivo(hastaMillon(grupo)) + " " + GRUPOS[i] + (grupo == 1 ? "ÓN" : "ONES"), texto);
            n = partes[0];
        }
        return texto;
    }

    private static String hastaMillon(int n) {
        int miles = n / 1000;
        String resto = hastaMil(n % 1000);
        if (miles == 0) return resto;
        return unir(miles == 1 ? "MIL" : anteSustantivo(hastaMil(miles)) + " MIL", resto);
    }

    private static String hastaMil(int n) {
        if (n == 100) return "CIEN";
        int resto = n % 100;
        String decenas = resto < 30
                ? HASTA_29[resto]
                : DECENAS[resto / 10] + (resto % 10 == 0 ? "" : " Y " + HASTA_29[resto % 10]);
        return unir(CENTENAS[n / 100], decenas);
    }

    /** «Uno» se acorta delante de mil y de millones: «veintiún mil», «treinta y un millones». */
    private static String anteSustantivo(String numero) {
        if (numero.endsWith("VEINTIUNO")) return numero.substring(0, numero.length() - 3) + "ÚN";
        return numero.endsWith("UNO") ? numero.substring(0, numero.length() - 1) : numero;
    }

    private static String unir(String a, String b) {
        return a.isEmpty() || b.isEmpty() ? a + b : a + " " + b;
    }
}
