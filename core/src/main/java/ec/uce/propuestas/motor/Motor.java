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
 * <p>El redondeo lo decide {@link ReglaRedondeo} (plan 048): siete puntos, cada uno sin redondear o
 * con 2 a 5 decimales, y los empates hacia arriba o al par. La regla por defecto es la del plan 046, con la que cierran los
 * 309 APU que publicó la entidad en el proceso COTO-CSB-TU-2025-001.
 */
public final class Motor {

    private Motor() {}

    /**
     * Compute a single APU from its snapshot and parameters.
     * Computation order per §16: N first (so HM has a base), then M (HM prepended), then O, then P.
     */
    public static ApuCalculado calcularApu(ApuSnapshot in, ParametrosCalculo p) {
        ReglaRedondeo regla = p.regla();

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

        // 1) Compute MANO_OBRA rows → subtotalN
        List<FilaCalculada> filasNCalc = new ArrayList<>();
        BigDecimal subtotalN = BigDecimal.ZERO;
        for (FilaSnapshot f : filasMO) {
            FilaCalculada fc = CalculadorFila.calcularManoObra(f, regla);
            filasNCalc.add(fc);
            subtotalN = subtotalN.add(fc.costoFila());
        }
        subtotalN = regla.redondear(subtotalN, regla.subtotales());

        // 2) HM = %HM × subtotalN ya cerrado, con los decimales de una fila. El % propio del APU prevalece sobre el del
        // proyecto.
        BigDecimal costoHm = BigDecimal.ZERO;
        FilaCalculada hmCalc = null;
        if (hmRow != null) {
            BigDecimal pctHm = in.porcentajeHerramientaMenor() != null
                    ? in.porcentajeHerramientaMenor()
                    : p.porcentajeHerramientaMenor();
            costoHm = regla.redondear(pctHm.multiply(subtotalN), regla.costoFila());
            hmCalc = new FilaCalculada(SeccionTipo.EQUIPO, true, hmRow.cantidad(), null, null, null, costoHm);
        }

        // 3) Non-HM EQUIPO rows
        List<FilaCalculada> filasMCalc = new ArrayList<>();
        if (hmCalc != null) filasMCalc.add(hmCalc);
        BigDecimal subtotalM = costoHm;
        for (FilaSnapshot f : filasEquipo) {
            FilaCalculada fc = CalculadorFila.calcularEquipo(f, regla);
            filasMCalc.add(fc);
            subtotalM = subtotalM.add(fc.costoFila());
        }
        subtotalM = regla.redondear(subtotalM, regla.subtotales());

        // 4) MATERIAL rows → subtotalO
        List<FilaCalculada> filasOCalc = new ArrayList<>();
        BigDecimal subtotalO = BigDecimal.ZERO;
        for (FilaSnapshot f : filasMaterial) {
            FilaCalculada fc = CalculadorFila.calcularMaterial(f, regla);
            filasOCalc.add(fc);
            subtotalO = subtotalO.add(fc.costoFila());
        }
        subtotalO = regla.redondear(subtotalO, regla.subtotales());

        // 5) TRANSPORTE rows → subtotalP
        List<FilaCalculada> filasPCalc = new ArrayList<>();
        BigDecimal subtotalP = BigDecimal.ZERO;
        for (FilaSnapshot f : filasTransporte) {
            FilaCalculada fc = CalculadorFila.calcularTransporte(f, regla);
            filasPCalc.add(fc);
            subtotalP = subtotalP.add(fc.costoFila());
        }
        subtotalP = regla.redondear(subtotalP, regla.subtotales());

        // 6) CD, CI y precio unitario, cada uno con su punto de la regla. CT es CD + CI sin más.
        // Plan 015 (P-24/S-24 withdrawn): no discount stage. CI = CD × %CI,
        // CT = CD + CI, with %CI cascading ApuSnapshot → project default → 0.
        BigDecimal costoDirecto =
                regla.redondear(subtotalM.add(subtotalN).add(subtotalO).add(subtotalP), regla.costoDirecto());

        // Plan 014 no-links: %CI override lives on ApuSnapshot (per-APU).
        BigDecimal pctCi;
        if (in.porcentajeIndirecto() != null) {
            pctCi = in.porcentajeIndirecto();
        } else if (p.porcentajeIndirectoDefault() != null) {
            pctCi = p.porcentajeIndirectoDefault();
        } else {
            pctCi = BigDecimal.ZERO;
        }

        BigDecimal costoIndirecto = regla.redondear(costoDirecto.multiply(pctCi), regla.costoIndirecto());

        BigDecimal costoTotal = costoDirecto.add(costoIndirecto);
        BigDecimal precioUnitario = regla.redondear(costoTotal, regla.precioUnitario());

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
                costoTotal,
                precioUnitario);
    }

    /**
     * Compute the full budget version: all APUs, chapter totals, weighted progress.
     */
    public static VersionCalculada consolidar(VersionSnapshot v) {
        return Consolidador.consolidar(v);
    }
}
