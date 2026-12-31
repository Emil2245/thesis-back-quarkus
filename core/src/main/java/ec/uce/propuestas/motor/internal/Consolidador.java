package ec.uce.propuestas.motor.internal;

import ec.uce.propuestas.motor.*;
import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Package-private helper. Consolidates a full VersionSnapshot into a VersionCalculada.
 *
 * <p><b>Redondeo (plan 048).</b> El precio unitario del rubro es {@link ApuCalculado#precioUnitario()}
 * tal cual: aquí no se vuelve a redondear. {@code precioTotal = cantidad × precioUnitario} sigue el
 * punto {@code renglon} de la regla y se conserva a escala 6; los totales de capítulo y el total
 * general suman esos importes. Los 2 decimales del total son de presentación, como en el presupuesto
 * publicado de Tulcán (redondear allí cada renglón daría 395 115.36 en lugar de 395 115.32).
 */
public final class Consolidador {

    private Consolidador() {}

    private static final MathContext MC = new MathContext(20, RoundingMode.HALF_UP);
    private static final int SCALE = 6;
    private static final int SCALE_PCT = 4;

    public static VersionCalculada consolidar(VersionSnapshot v) {
        ParametrosCalculo params = v.parametrosProyecto();

        // 1. Collect all unique APUs from rubros in the version (auxiliares first by snapshot contract)
        //    Compute each APU once.
        Map<String, ApuCalculado> apusCalculados = new LinkedHashMap<>();
        collectAndComputeApus(v.capitulosRaiz(), params, apusCalculados);

        // 2. Build rubros with computed prices (PU = precio unitario del APU).
        List<RubroConPrecio> rubros = new ArrayList<>();
        collectRubros(v.capitulosRaiz(), apusCalculados, params.regla(), rubros);

        // 3. Compute chapter totals (flat, in-order traversal).
        //    Aggregate the same rubro precioTotal (no recomputation
        //    from raw apu.costoTotal).
        List<CapituloConTotal> capitulos = new ArrayList<>();
        BigDecimal totalGeneral = BigDecimal.ZERO;
        for (CapituloSnapshot cap : v.capitulosRaiz()) {
            BigDecimal capTotal = computeCapituloTotal(cap, apusCalculados, params.regla(), capitulos);
            totalGeneral = totalGeneral.add(capTotal);
        }
        totalGeneral = totalGeneral.setScale(SCALE, RoundingMode.HALF_UP);

        // 4. Compute peso ponderado per rubro
        List<PesoPonderado> pesos = new ArrayList<>();
        for (RubroConPrecio r : rubros) {
            BigDecimal peso = totalGeneral.compareTo(BigDecimal.ZERO) == 0
                    ? BigDecimal.ZERO
                    : r.precioTotal()
                            .multiply(new BigDecimal("100"), MC)
                            .divide(totalGeneral, SCALE_PCT, RoundingMode.HALF_UP);
            pesos.add(new PesoPonderado(r.codigo(), peso));
        }

        // 5. Compute schedule advances if cronograma present
        List<AvancePeriodo> avances = new ArrayList<>();
        if (v.cronograma() != null) {
            CronogramaSnapshot cron = v.cronograma();
            // Build a lookup: rubroCodigo → pesoPonderado
            Map<String, BigDecimal> pesoPorRubro = new LinkedHashMap<>();
            for (PesoPonderado pp : pesos) {
                pesoPorRubro.put(pp.rubroCodigo(), pp.pesoPct());
            }
            for (int t = 1; t <= cron.numeroPeriodos(); t++) {
                BigDecimal avanceAcumulado = BigDecimal.ZERO;
                for (ActividadSnapshot act : cron.actividades()) {
                    BigDecimal avancePct = act.avancePorPeriodo().getOrDefault(t, BigDecimal.ZERO);
                    avanceAcumulado = avanceAcumulado.add(avancePct);
                }
                avances.add(new AvancePeriodo(t, avanceAcumulado.setScale(SCALE_PCT, RoundingMode.HALF_UP)));
            }
        }

        return new VersionCalculada(apusCalculados, rubros, capitulos, totalGeneral, pesos, avances);
    }

    private static void collectAndComputeApus(
            List<CapituloSnapshot> caps, ParametrosCalculo params, Map<String, ApuCalculado> result) {
        for (CapituloSnapshot cap : caps) {
            collectAndComputeApus(cap.subcapitulos(), params, result);
            for (RubroSnapshot rubro : cap.rubros()) {
                String cod = rubro.apu().codigo();
                if (!result.containsKey(cod)) {
                    result.put(cod, Motor.calcularApu(rubro.apu(), params));
                }
            }
        }
    }

    private static BigDecimal precioTotal(RubroSnapshot r, ApuCalculado apu, ReglaRedondeo regla) {
        return regla.redondear(r.cantidad().multiply(apu.precioUnitario()), regla.renglon())
                .setScale(SCALE, RoundingMode.HALF_UP);
    }

    private static void collectRubros(
            List<CapituloSnapshot> caps,
            Map<String, ApuCalculado> apus,
            ReglaRedondeo regla,
            List<RubroConPrecio> result) {
        for (CapituloSnapshot cap : caps) {
            collectRubros(cap.subcapitulos(), apus, regla, result);
            for (RubroSnapshot r : cap.rubros()) {
                ApuCalculado apu = apus.get(r.apu().codigo());
                result.add(
                        new RubroConPrecio(r.codigo(), r.cantidad(), apu.precioUnitario(), precioTotal(r, apu, regla)));
            }
        }
    }

    /**
     * Recursively compute chapter total aggregating the SAME {@code precioTotal}
     * produced by {@link #precioTotal(RubroSnapshot, ApuCalculado, ReglaRedondeo)}. This guarantees that {@code totalGeneral} = sum of
     * chapter totals = sum of rubro {@code precioTotal}, all at the same scale.
     *
     * <p>Appends this chapter (and sub-chapters) to the flat list.
     */
    private static BigDecimal computeCapituloTotal(
            CapituloSnapshot cap, Map<String, ApuCalculado> apus, ReglaRedondeo regla, List<CapituloConTotal> result) {
        BigDecimal total = BigDecimal.ZERO;

        // Sub-chapters first
        for (CapituloSnapshot sub : cap.subcapitulos()) {
            BigDecimal subTotal = computeCapituloTotal(sub, apus, regla, result);
            total = total.add(subTotal);
        }

        // Direct rubros — same formula as collectRubros, so the sums match.
        for (RubroSnapshot r : cap.rubros()) {
            ApuCalculado apu = apus.get(r.apu().codigo());
            total = total.add(precioTotal(r, apu, regla));
        }

        total = total.setScale(SCALE, RoundingMode.HALF_UP);
        result.add(new CapituloConTotal(cap.item(), cap.depth(), total));
        return total;
    }
}
