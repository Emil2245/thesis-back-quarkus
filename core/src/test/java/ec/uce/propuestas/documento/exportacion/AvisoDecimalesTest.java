package ec.uce.propuestas.documento.exportacion;

import static org.junit.jupiter.api.Assertions.assertEquals;

import ec.uce.propuestas.motor.ApuCalculado;
import ec.uce.propuestas.motor.ReglaRedondeo;
import ec.uce.propuestas.motor.SeccionTipo;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** Solo cuenta lo que de verdad se imprime en cada documento (plan 067). */
class AvisoDecimalesTest {
    private static final BigDecimal DOS = new BigDecimal("10.120000");
    private static final BigDecimal TRES = new BigDecimal("10.123000");
    private static final ReglaRedondeo SIN_REDONDEAR = new ReglaRedondeo(null, null, null, null, null, 2, null);
    private static final ReglaRedondeo A_2 = new ReglaRedondeo(2, 2, 2, 2, 2, 2, 2);
    private static final List<String> REGLA = List.of("decimales-por-regla");

    @Test
    void los_ceros_finales_no_cuentan() {
        assertEquals(List.of(), apus(SIN_REDONDEAR, true, SeccionTipo.EQUIPO, DOS, DOS, DOS, DOS));
    }

    @Test
    void el_subtotal_cuenta_solo_si_se_imprime() {
        assertEquals(REGLA, apus(SIN_REDONDEAR, true, SeccionTipo.EQUIPO, DOS, DOS, TRES, DOS));
        assertEquals(List.of(), apus(SIN_REDONDEAR, false, SeccionTipo.EQUIPO, DOS, DOS, TRES, DOS));
    }

    /** Materiales y transporte no tienen columna de costo hora. */
    @Test
    void el_costo_hora_cuenta_solo_donde_hay_columna() {
        assertEquals(REGLA, apus(SIN_REDONDEAR, true, SeccionTipo.EQUIPO, TRES, DOS, DOS, DOS));
        assertEquals(List.of(), apus(SIN_REDONDEAR, true, SeccionTipo.MATERIAL, TRES, DOS, DOS, DOS));
    }

    /** Con el paso a 2 el documento imprime 10.12 aunque el valor guardado traiga más. */
    @Test
    void lo_que_el_documento_redondea_a_dos_no_cuenta() {
        assertEquals(List.of(), apus(A_2, true, SeccionTipo.MATERIAL, DOS, TRES, TRES, TRES));
        assertEquals(REGLA, apus(SIN_REDONDEAR, true, SeccionTipo.MATERIAL, DOS, DOS, DOS, TRES));
    }

    @Test
    void en_el_presupuesto_cuentan_el_precio_el_renglon_y_el_capitulo() {
        assertEquals(List.of(), presupuesto(DOS, DOS, DOS));
        assertEquals(REGLA, presupuesto(TRES, DOS, DOS));
        assertEquals(REGLA, presupuesto(DOS, TRES, DOS));
        assertEquals(REGLA, presupuesto(DOS, DOS, TRES));
    }

    @Test
    void en_el_pie_del_apu_cuentan_el_indirecto_el_total_y_el_valor_ofertado() {
        assertEquals(List.of(), pie(DOS, DOS, DOS));
        assertEquals(REGLA, pie(TRES, DOS, DOS));
        assertEquals(REGLA, pie(DOS, TRES, DOS));
        // El precio unitario va a 2 con esta regla; con 5 decimales se imprime entero.
        assertEquals(List.of(), pie(DOS, DOS, TRES));
        var a5 = new ReglaRedondeo(null, null, null, null, null, 5, null);
        assertEquals(
                REGLA,
                codigos(
                        snapshot(a5, true, SeccionTipo.MATERIAL, DOS, DOS, DOS, DOS, DOS, DOS, TRES, DOS, DOS),
                        "apus"));
    }

    @Test
    void en_el_presupuesto_cuentan_tambien_los_subcapitulos() {
        var s = snapshot(SIN_REDONDEAR, true, SeccionTipo.MATERIAL, DOS, DOS, DOS, DOS, DOS, DOS, DOS, TRES, DOS);
        var raiz = new SnapshotDocumento.Capitulo(
                UUID.randomUUID(), "1", "Raíz", (short) 1, DOS, s.capitulos(), List.of());
        var anidado = new SnapshotDocumento(
                s.presupuestoId(),
                s.version(),
                s.vigente(),
                s.notas(),
                s.total(),
                s.proyecto(),
                s.parametros(),
                s.display(),
                s.firmantes(),
                List.of(raiz),
                s.apus(),
                s.preflight());
        assertEquals(REGLA, codigos(anidado, "presupuesto"));
    }

    private static List<String> pie(BigDecimal indirecto, BigDecimal total, BigDecimal ofertado) {
        return codigos(
                snapshot(
                        SIN_REDONDEAR,
                        true,
                        SeccionTipo.MATERIAL,
                        DOS,
                        DOS,
                        DOS,
                        DOS,
                        indirecto,
                        total,
                        ofertado,
                        DOS,
                        DOS),
                "apus");
    }

    private static List<String> presupuesto(BigDecimal precio, BigDecimal renglon, BigDecimal capitulo) {
        var s = snapshot(
                SIN_REDONDEAR, true, SeccionTipo.MATERIAL, TRES, TRES, TRES, TRES, DOS, DOS, precio, renglon, capitulo);
        return codigos(s, "presupuesto");
    }

    private static List<String> apus(
            ReglaRedondeo regla,
            boolean subtotales,
            SeccionTipo tipo,
            BigDecimal costoHora,
            BigDecimal costo,
            BigDecimal subtotal,
            BigDecimal costoDirecto) {
        var s = snapshot(regla, subtotales, tipo, costoHora, costo, subtotal, costoDirecto, DOS, DOS, DOS, TRES, TRES);
        return codigos(s, "apus");
    }

    private static List<String> codigos(SnapshotDocumento s, String documento) {
        return AvisoDecimales.de(s, documento).stream()
                .map(PreflightDocumento.Detalle::codigo)
                .toList();
    }

    private static SnapshotDocumento snapshot(
            ReglaRedondeo regla,
            boolean subtotales,
            SeccionTipo tipo,
            BigDecimal costoHora,
            BigDecimal costo,
            BigDecimal subtotal,
            BigDecimal costoDirecto,
            BigDecimal costoIndirecto,
            BigDecimal costoTotal,
            BigDecimal precio,
            BigDecimal renglon,
            BigDecimal capitulo) {
        var apu = UUID.randomUUID();
        // Cantidad y rendimiento con más decimales: nunca cuentan.
        var fila = new SnapshotDocumento.Detalle(
                UUID.randomUUID(), (short) 1, false, "Fila", "u", TRES, TRES, null, null, DOS, costoHora, costo, null);
        var nada = BigDecimal.ZERO;
        // Sin filas del motor la proyección imprime los importes guardados.
        var calculado = new ApuCalculado("A", List.of(), nada, nada, nada, nada, nada, nada, nada, nada, nada);
        var analisis = new SnapshotDocumento.Apu(
                apu,
                "A",
                "APU",
                "u",
                null,
                null,
                null,
                costoDirecto,
                costoIndirecto,
                costoTotal,
                calculado,
                List.of(new SnapshotDocumento.Seccion(tipo, (short) 1, subtotal, List.of(fila))));
        var rubro = new SnapshotDocumento.Rubro(
                UUID.randomUUID(), apu, "1.1", "A", "Rubro", "u", TRES, precio, renglon, new BigDecimal("33.33333333"));
        var porcentaje = new BigDecimal("0.123456");
        return new SnapshotDocumento(
                UUID.randomUUID(),
                (short) 1,
                true,
                null,
                TRES,
                null,
                new SnapshotDocumento.Parametros(
                        porcentaje,
                        porcentaje,
                        false,
                        porcentaje,
                        "USD",
                        true,
                        false,
                        subtotales,
                        subtotales,
                        false,
                        false,
                        null,
                        "ITEM",
                        regla),
                new SnapshotDocumento.Display(2, 4),
                List.of(),
                List.of(new SnapshotDocumento.Capitulo(
                        UUID.randomUUID(), "1", "Obra", (short) 1, capitulo, List.of(), List.of(rubro))),
                List.of(analisis),
                null);
    }
}
