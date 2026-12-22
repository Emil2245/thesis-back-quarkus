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
 * <p><b>Regla de redondeo (plan 046).</b> El costo total del APU ya llega con 2 decimales, porque
 * {@link Motor#calcularApu} redondea cada fila, la herramienta menor y el indirecto. Por eso el precio
 * unitario del rubro es el costo total tal cual: aquí no se redondea ni se trunca nada más.
 * {@code precioTotal = cantidad × precioUnitario} se conserva a escala 6 y los totales de capítulo y
 * el total general suman esos importes; los 2 decimales del total son de presentación, como en el
 * presupuesto publicado (redondear cada renglón daría 395 115.36 en lugar de 395 115.32).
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

        // 2. Build rubros with computed prices (PU = costo total del APU).
        List<RubroConPrecio> rubros = new ArrayList<>();
        collectRubros(v.capitulosRaiz(), apusCalculados, rubros);

        // 3. Compute chapter totals (flat, in-order traversal).
        //    Aggregate the same rubro precioTotal (no recomputation
        //    from raw apu.costoTotal).
        List<CapituloConTotal> capitulos = new ArrayList<>();
        BigDecimal totalGeneral = BigDecimal.ZERO;
        for (CapituloSnapshot cap : v.capitulosRaiz()) {
            BigDecimal capTotal = computeCapituloTotal(cap, apusCalculados, capitulos);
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

    /**
     * El costo total es suma de importes a 2 decimales; {@code UNNECESSARY} hace fallar el cálculo si
     * esa garantía se rompiera, en lugar de corregirla en silencio.
     */
    private static BigDecimal precioUnitario(ApuCalculado apu) {
        return apu.costoTotal().setScale(2, RoundingMode.UNNECESSARY);
    }

    private static BigDecimal precioTotal(RubroSnapshot r, ApuCalculado apu) {
        return r.cantidad().multiply(precioUnitario(apu)).setScale(SCALE, RoundingMode.HALF_UP);
    }

    private static void collectRubros(
            List<CapituloSnapshot> caps, Map<String, ApuCalculado> apus, List<RubroConPrecio> result) {
        for (CapituloSnapshot cap : caps) {
            collectRubros(cap.subcapitulos(), apus, result);
            for (RubroSnapshot r : cap.rubros()) {
                ApuCalculado apu = apus.get(r.apu().codigo());
                result.add(new RubroConPrecio(r.codigo(), r.cantidad(), precioUnitario(apu), precioTotal(r, apu)));
            }
        }
    }

    /**
     * Recursively compute chapter total aggregating the SAME {@code precioTotal}
     * produced by {@link #precioTotal(RubroSnapshot, ApuCalculado)}. This guarantees that {@code totalGeneral} = sum of
     * chapter totals = sum of rubro {@code precioTotal}, all at the same scale.
     *
     * <p>Appends this chapter (and sub-chapters) to the flat list.
     */
    private static BigDecimal computeCapituloTotal(
            CapituloSnapshot cap, Map<String, ApuCalculado> apus, List<CapituloConTotal> result) {
        BigDecimal total = BigDecimal.ZERO;

        // Sub-chapters first
        for (CapituloSnapshot sub : cap.subcapitulos()) {
            BigDecimal subTotal = computeCapituloTotal(sub, apus, result);
            total = total.add(subTotal);
        }

        // Direct rubros — same formula as collectRubros, so the sums match.
        for (RubroSnapshot r : cap.rubros()) {
            ApuCalculado apu = apus.get(r.apu().codigo());
            total = total.add(precioTotal(r, apu));
        }

        total = total.setScale(SCALE, RoundingMode.HALF_UP);
        result.add(new CapituloConTotal(cap.item(), cap.depth(), total));
        return total;
    }
}
