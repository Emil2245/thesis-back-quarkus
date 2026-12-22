package ec.uce.propuestas.motor;

import ec.uce.propuestas.motor.internal.CalculadorFila;
import ec.uce.propuestas.motor.internal.Consolidador;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

/**
 * Pure-Java facade for all APU calculation logic.
 * No framework annotations, no I/O, no DB. Thread-safe (all stateless).
 *
 * <p>Regla de redondeo (plan 046): el costo de cada fila, la herramienta menor y el costo indirecto
 * se redondean a 2 decimales {@code HALF_UP}. Los subtotales, el costo directo y el costo total son
 * sumas exactas de esos importes, de modo que el APU impreso suma lo que muestra. Es la regla con la
 * que cierran los 309 APU que publicó la entidad en el proceso COTO-CSB-TU-2025-001.
 */
public final class Motor {

    private Motor() {}

    /**
     * Compute a single APU from its snapshot and parameters.
     * Computation order per §16: N first (so HM has a base), then M (HM prepended), then O, then P.
     */
    public static ApuCalculado calcularApu(ApuSnapshot in, ParametrosCalculo p) {
        // Partition rows by section
        List<FilaSnapshot> filasEquipo = new ArrayList<>();
        FilaSnapshot hmRow = null;
        List<FilaSnapshot> filasMO = new ArrayList<>();
        List<FilaSnapshot> filasMaterial = new ArrayList<>();
        List<FilaSnapshot> filasTransporte = new ArrayList<>();

        for (FilaSnapshot f : in.filas()) {
            if (f.seccion() == SeccionTipo.EQUIPO) {
                if (f.esHerramientaMenor()) {
                    hmRow = f;
                } else {
                    filasEquipo.add(f);
                }
            } else if (f.seccion() == SeccionTipo.MANO_OBRA) {
                filasMO.add(f);
            } else if (f.seccion() == SeccionTipo.MATERIAL) {
                filasMaterial.add(f);
            } else if (f.seccion() == SeccionTipo.TRANSPORTE) {
                filasTransporte.add(f);
            }
        }

        // 1) Compute MANO_OBRA rows → subtotalN (suma de filas ya redondeadas)
        List<FilaCalculada> filasNCalc = new ArrayList<>();
        BigDecimal subtotalN = BigDecimal.ZERO;
        for (FilaSnapshot f : filasMO) {
            FilaCalculada fc = CalculadorFila.calcularManoObra(f);
            filasNCalc.add(fc);
            subtotalN = subtotalN.add(fc.costoFila());
        }

        // 2) HM = %HM × subtotalN, a 2 decimales. El % propio del APU prevalece sobre el del proyecto.
        BigDecimal costoHm = BigDecimal.ZERO;
        FilaCalculada hmCalc = null;
        if (hmRow != null) {
            BigDecimal pctHm = in.porcentajeHerramientaMenor() != null
                    ? in.porcentajeHerramientaMenor()
                    : p.porcentajeHerramientaMenor();
            costoHm = CalculadorFila.redondearCosto(pctHm.multiply(subtotalN));
            hmCalc = new FilaCalculada(SeccionTipo.EQUIPO, true, hmRow.cantidad(), null, null, null, costoHm);
        }

        // 3) Non-HM EQUIPO rows
        List<FilaCalculada> filasMCalc = new ArrayList<>();
        if (hmCalc != null) filasMCalc.add(hmCalc);
        BigDecimal subtotalM = costoHm;
        for (FilaSnapshot f : filasEquipo) {
            FilaCalculada fc = CalculadorFila.calcularEquipo(f);
            filasMCalc.add(fc);
            subtotalM = subtotalM.add(fc.costoFila());
        }

        // 4) MATERIAL rows → subtotalO
        List<FilaCalculada> filasOCalc = new ArrayList<>();
        BigDecimal subtotalO = BigDecimal.ZERO;
        for (FilaSnapshot f : filasMaterial) {
            FilaCalculada fc = CalculadorFila.calcularMaterial(f);
            filasOCalc.add(fc);
            subtotalO = subtotalO.add(fc.costoFila());
        }

        // 5) TRANSPORTE rows → subtotalP
        List<FilaCalculada> filasPCalc = new ArrayList<>();
        BigDecimal subtotalP = BigDecimal.ZERO;
        for (FilaSnapshot f : filasTransporte) {
            FilaCalculada fc = CalculadorFila.calcularTransporte(f);
            filasPCalc.add(fc);
            subtotalP = subtotalP.add(fc.costoFila());
        }

        // 6) CD y CT son sumas exactas; solo CI se redondea a 2 decimales.
        // Plan 015 (P-24/S-24 withdrawn): no discount stage. CI = CD × %CI,
        // CT = CD + CI, with %CI cascading ApuSnapshot → project default → 0.
        BigDecimal costoDirecto = subtotalM.add(subtotalN).add(subtotalO).add(subtotalP);

        // Plan 014 no-links: %CI override lives on ApuSnapshot (per-APU).
        BigDecimal pctCi;
        if (in.porcentajeIndirecto() != null) {
            pctCi = in.porcentajeIndirecto();
        } else if (p.porcentajeIndirectoDefault() != null) {
            pctCi = p.porcentajeIndirectoDefault();
        } else {
            pctCi = BigDecimal.ZERO;
        }

        BigDecimal costoIndirecto = CalculadorFila.redondearCosto(costoDirecto.multiply(pctCi));

        BigDecimal costoTotal = costoDirecto.add(costoIndirecto);

        // Build full fila list in presentation order: M (HM first), N, O, P
        List<FilaCalculada> todasFilas = new ArrayList<>();
        todasFilas.addAll(filasMCalc);
        todasFilas.addAll(filasNCalc);
        todasFilas.addAll(filasOCalc);
        todasFilas.addAll(filasPCalc);

        return new ApuCalculado(
                in.codigo(),
                todasFilas,
                subtotalM,
                subtotalN,
                subtotalO,
                subtotalP,
                costoHm,
                costoDirecto,
                costoIndirecto,
                costoTotal);
    }

    /**
     * Compute the full budget version: all APUs, chapter totals, weighted progress.
     */
    public static VersionCalculada consolidar(VersionSnapshot v) {
        return Consolidador.consolidar(v);
    }
}
