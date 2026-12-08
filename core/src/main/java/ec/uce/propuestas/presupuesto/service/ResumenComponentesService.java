package ec.uce.propuestas.presupuesto.service;

import ec.uce.propuestas.apu.entity.Apu;
import ec.uce.propuestas.apu.repository.ApuRepository;
import ec.uce.propuestas.apu.service.ApuCalculoService;
import ec.uce.propuestas.common.ProblemaException;
import ec.uce.propuestas.motor.ApuCalculado;
import ec.uce.propuestas.motor.SeccionTipo;
import ec.uce.propuestas.presupuesto.dto.ResumenComponentesResponse;
import ec.uce.propuestas.presupuesto.entity.Presupuesto;
import ec.uce.propuestas.presupuesto.entity.Rubro;
import ec.uce.propuestas.presupuesto.repository.PresupuestoRepository;
import ec.uce.propuestas.presupuesto.repository.RubroRepository;
import ec.uce.propuestas.proyecto.entity.ParametrosProyecto;
import ec.uce.propuestas.proyecto.service.ParametrosProyectoService;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Plan 023 — capa de servicio del resumen por componente (P-30).
 *
 * <p>Reglas de la respuesta (Plan 023, lock):
 * <ul>
 *   <li>{@code porComponente}: mapa {@code <SeccionTipo, String>} en orden
 *       canónico {@code EQUIPO, MANO_OBRA, MATERIAL, TRANSPORTE}. Cada valor
 *       es la contribución directa M/N/O/P
 *       {@code Σ (subtotal × rubro.cantidad)}, <b>conciliada con la frontera
 *       APU→Rubro</b>: por rubro, el costo directo se acota a
 *       {@code rubro.precioTotal} (cantidad × PU_2dp_DOWN) y se reparte por
 *       mayor resto a escala 6.</li>
 *   <li>{@code costoIndirecto}: línea propia con
 *       {@code Σ (rubro.precioTotal − Σ componentes del rubro)}: el CI más el
 *       neto del truncamiento de frontera (nunca negativo). Invariante:
 *       {@code Σ porComponente + costoIndirecto == totalGeneral} exacto a
 *       escala 6 y ningún componente excede el total. (Antes de este cambio
 *       los componentes se calculaban de subtotales sin truncar y podían
 *       superar el total; la disociación original buscaba mostrar el aporte
 *       directo por sección sin CI, intención que se conserva: los
 *       componentes siguen siendo costo directo.)</li>
 *   <li>{@code totalGeneral}: cadena decimal a escala 6 con
 *       {@code HALF_UP}. Proviene del write-through
 *       {@code presupuesto.total} (que ahora SÍ es igual a Σ componentes +
 *       costoIndirecto).</li>
 *   <li>{@code ivaReferencial}: {@code totalGeneral × ParametrosProyecto.iva}
 *       con la precisión natural {@code BigDecimal}, redondeado a escala
 *       6 con {@code HALF_UP} sólo en la serialización.</li>
 *   <li>{@code totalConIva}: {@code totalGeneral + ivaReferencial} a
 *       precisión natural, escalado a 6 con {@code HALF_UP} sólo al
 *       serializar.</li>
 * </ul>
 *
 * <p>El servicio es estrictamente read-only — no abre transacciones
 * nuevas, no escribe en BD. Se anota {@code @Transactional} (REQUIRED,
 * default) por consistencia: si el caller ya tiene una transacción
 * abierta, comparte su contexto; sin transacción propia, Quarkus
 * gestiona la lectura con auto-commit. El método interno
 * {@link #seccionSubtotal(ApuCalculado, SeccionTipo)} reutiliza el
 * cálculo del motor a través de {@link ApuCalculoService#calcular(Apu)},
 * introducido en este plan como seam read-only.</p>
 *
 * <p>Errores (07-api-contract.md §6):
 * <ul>
 *   <li>404 {@code no-encontrado}: presupuesto ajeno o inexistente
 *       (RNF-05: nunca 403).</li>
 * </ul>
 *
 * <p>Decisiones locked:
 * <ul>
 *   <li>No se duplica la regla de redondeo workbook-consistent (la
 *       frontera APU→Rubro vive en {@code motor/internal/Consolidador});
 *       {@code ApuCalculoService.calcular} reutiliza el cálculo del
 *       motor tal cual.</li>
 *   <li>No se introduce cache de {@link ApuCalculado} (sería I-08 +
 *       P-26 stop condition; el árbol real IESS con 298 rubros
 *       permanece sub-segundo en esta versión).</li>
 * </ul>
 */
@ApplicationScoped
public class ResumenComponentesService {

    /** Escala contractual para serialización de decimales en el resumen (P-30). */
    private static final int ESCALA = 6;

    /** Orden canónico del {@code porComponente} en el JSON (P-30 contrato estable). */
    private static final List<SeccionTipo> ORDEN_CANONICO =
            List.of(SeccionTipo.EQUIPO, SeccionTipo.MANO_OBRA, SeccionTipo.MATERIAL, SeccionTipo.TRANSPORTE);

    /**
     * ApuCalculado neutro (todos los subtotales/totales a 0) usado como
     * defensa por si D-09 fallara y un rubro apuntase a un APU inexistente.
     * No se invoca al motor ni se toca la BD: evita que el resumen 500 al
     * construir un agregado parcialmente roto.
     */
    private static final ApuCalculado APU_CALCULADO_VACIO = new ApuCalculado(
            "",
            List.of(),
            BigDecimal.ZERO,
            BigDecimal.ZERO,
            BigDecimal.ZERO,
            BigDecimal.ZERO,
            BigDecimal.ZERO,
            BigDecimal.ZERO,
            BigDecimal.ZERO,
            BigDecimal.ZERO);

    @Inject
    PresupuestoRepository presupuestoRepository;

    @Inject
    RubroRepository rubroRepository;

    @Inject
    ApuRepository apuRepository;

    @Inject
    ApuCalculoService apuCalculoService;

    @Inject
    ParametrosProyectoService parametrosProyectoService;

    /**
     * Construye el resumen por componente del presupuesto. Read-only: no
     * escribe en BD. Devuelve {@code null}-free {@link ResumenComponentesResponse}.
     */
    @Transactional
    public ResumenComponentesResponse obtenerResumen(UUID presupuestoPublicId, Long callerUsuarioId) {
        Presupuesto presupuesto = presupuestoRepository
                .findByPublicIdAndOwnerScope(presupuestoPublicId, callerUsuarioId)
                .orElseThrow(() -> ProblemaException.noEncontrado("Presupuesto no encontrado"));

        List<Rubro> rubros = rubroRepository.listarPorPresupuesto(presupuesto.id);

        // Acumuladores por sección (orden canónico EQUIPO, MANO_OBRA, MATERIAL, TRANSPORTE).
        Map<SeccionTipo, BigDecimal> acumulado = new LinkedHashMap<>();
        for (SeccionTipo tipo : ORDEN_CANONICO) {
            acumulado.put(tipo, BigDecimal.ZERO);
        }

        // Cache de ApuCalculado por apuId para no recalcular el mismo APU varias
        // veces si está en varios rubros (no debería pasar por D-09 1:1, pero
        // defendemos contra regresiones y reduce round-trips en fixtures de prueba).
        Map<Long, ApuCalculado> cache = new java.util.HashMap<>();
        BigDecimal costoIndirecto = BigDecimal.ZERO;

        for (Rubro r : rubros) {
            ApuCalculado calc = cache.computeIfAbsent(r.apuId, apuId -> {
                Apu apu = apuRepository.findById(apuId);
                if (apu == null) {
                    // D-09 garantiza 1:1 rubro↔apu. Defensa: si faltara el
                    // APU, devolvemos un ApuCalculado neutro (sin invocar
                    // al motor ni tocar la BD) para no romper la suma.
                    return APU_CALCULADO_VACIO;
                }
                return apuCalculoService.calcular(apu);
            });

            // Conciliación con la frontera APU→Rubro: se reparte el precioTotal
            // del rubro (cantidad × PU_2dp_DOWN, ya persistido por el motor) entre
            // M/N/O/P y CI, de modo que Σ partes == Σ precioTotal == totalGeneral.
            BigDecimal precioTotal = r.precioTotal == null ? BigDecimal.ZERO : r.precioTotal;
            BigDecimal[] directo = new BigDecimal[ORDEN_CANONICO.size()];
            BigDecimal directoTotal = BigDecimal.ZERO;
            for (int i = 0; i < directo.length; i++) {
                directo[i] = seccionSubtotal(calc, ORDEN_CANONICO.get(i)).multiply(r.cantidad);
                directoTotal = directoTotal.add(directo[i]);
            }
            // El CD del rubro nunca puede exceder su precioTotal (el truncamiento
            // PU_2dp_DOWN puede dejar PT < cantidad × CD cuando %CI es ~0).
            BigDecimal objetivo = directoTotal.min(precioTotal).max(BigDecimal.ZERO);
            BigDecimal[] parte = repartir(objetivo, directo, directoTotal);
            BigDecimal sumaPartes = BigDecimal.ZERO;
            for (int i = 0; i < parte.length; i++) {
                acumulado.merge(ORDEN_CANONICO.get(i), parte[i], BigDecimal::add);
                sumaPartes = sumaPartes.add(parte[i]);
            }
            costoIndirecto = costoIndirecto.add(precioTotal.subtract(sumaPartes));
        }

        // Construye porComponente en LinkedHashMap con orden canónico
        LinkedHashMap<String, String> porComponente = new LinkedHashMap<>();
        for (SeccionTipo tipo : ORDEN_CANONICO) {
            porComponente.put(tipo.name(), escala6(acumulado.get(tipo)).toPlainString());
        }

        // totalGeneral: del write-through (NO de la suma de componentes)
        BigDecimal totalGeneral = presupuesto.total == null ? BigDecimal.ZERO : presupuesto.total;

        // IVA referencial: totalGeneral × ParametrosProyecto.iva (precisión natural).
        ParametrosProyecto params = parametrosProyectoService.obtenerEfectivosSinCrear(presupuesto.proyectoId);
        BigDecimal iva = params.iva == null ? BigDecimal.ZERO : params.iva;
        BigDecimal ivaReferencial = totalGeneral.multiply(iva);

        BigDecimal totalConIva = totalGeneral.add(ivaReferencial);

        return new ResumenComponentesResponse(
                porComponente,
                escala6(costoIndirecto).toPlainString(),
                escala6(totalGeneral).toPlainString(),
                escala6(ivaReferencial).toPlainString(),
                escala6(totalConIva).toPlainString());
    }


    /**
     * Reparte {@code objetivo} (escala 6) entre las partes en proporción a
     * {@code pesos}, por el método del mayor resto: cada parte se trunca a
     * escala 6 y las unidades 1e-6 sobrantes van a los mayores restos, de modo
     * que la suma es exactamente {@code objetivo}. Si {@code objetivo} ==
     * {@code sumaPesos} el resultado es cada peso a escala 6 (sin distorsión).
     */
    static BigDecimal[] repartir(BigDecimal objetivo, BigDecimal[] pesos, BigDecimal sumaPesos) {
        int n = pesos.length;
        BigDecimal[] out = new BigDecimal[n];
        BigDecimal meta = objetivo.setScale(ESCALA, RoundingMode.HALF_UP);
        if (sumaPesos.signum() <= 0) {
            for (int i = 0; i < n; i++) out[i] = BigDecimal.ZERO.setScale(ESCALA);
            return out;
        }
        BigDecimal[] resto = new BigDecimal[n];
        BigDecimal asignado = BigDecimal.ZERO;
        for (int i = 0; i < n; i++) {
            BigDecimal exacta = objetivo.multiply(pesos[i]).divide(sumaPesos, 12, RoundingMode.HALF_UP);
            out[i] = exacta.setScale(ESCALA, RoundingMode.DOWN);
            resto[i] = exacta.subtract(out[i]);
            asignado = asignado.add(out[i]);
        }
        long faltan = meta.subtract(asignado).movePointRight(ESCALA).longValueExact();
        BigDecimal unidad = BigDecimal.ONE.movePointLeft(ESCALA);
        while (faltan > 0) {
            int mejor = 0;
            for (int i = 1; i < n; i++) {
                if (resto[i].compareTo(resto[mejor]) > 0) mejor = i;
            }
            out[mejor] = out[mejor].add(unidad);
            resto[mejor] = BigDecimal.valueOf(-1);
            faltan--;
        }
        return out;
    }

    /**
     * Devuelve el subtotal de la sección del APU calculado. Reglas idénticas
     * a {@code motor/internal/Consolidador}: subtotalM incluye la fila HM,
     * subtotalN/O/P son las sumas directas de sus filas.
     */
    private static BigDecimal seccionSubtotal(ApuCalculado calc, SeccionTipo tipo) {
        return switch (tipo) {
            case EQUIPO -> calc.subtotalM();
            case MANO_OBRA -> calc.subtotalN();
            case MATERIAL -> calc.subtotalO();
            case TRANSPORTE -> calc.subtotalP();
        };
    }

    /** Escala fija 6 con HALF_UP — idéntico al contrato P-30 / PresupuestoMapper. */
    private static BigDecimal escala6(BigDecimal value) {
        BigDecimal nonNull = value == null ? BigDecimal.ZERO : value;
        return nonNull.setScale(ESCALA, RoundingMode.HALF_UP);
    }
}
