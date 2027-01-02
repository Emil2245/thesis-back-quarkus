package ec.uce.propuestas.documento.exportacion;

import ec.uce.propuestas.documento.exportacion.PreflightDocumento.Detalle;
import ec.uce.propuestas.motor.ReglaRedondeo;
import ec.uce.propuestas.motor.SeccionTipo;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;

/**
 * Avisa, sin bloquear, de los importes que el presupuesto o los APU imprimen con más de dos decimales: el modelo del
 * SERCOP de 2026 pide dos (plan 067). Cantidades, rendimientos y porcentajes no cuentan.
 */
final class AvisoDecimales {
    private static final Detalle POR_REGLA = new Detalle(
            "decimales-por-regla",
            "La regla de redondeo del proyecto deja importes con más de dos decimales; el modelo del SERCOP de 2026"
                    + " pide dos",
            List.of());
    private static final Detalle POR_INSUMOS = new Detalle(
            "decimales-por-insumos",
            "Hay tarifas o precios de insumos con más de dos decimales; el modelo del SERCOP de 2026 pide dos",
            List.of());

    private AvisoDecimales() {}

    static List<Detalle> de(SnapshotDocumento snapshot, String documento) {
        boolean regla;
        boolean insumos = false;
        if ("apus".equals(documento)) {
            var impreso = ApuDocumentoProyeccion.proyectar(snapshot);
            var decimales = Decimales.de(
                    impreso.parametros().reglaRedondeo(), impreso.display().precision());
            regla = impreso.apus().stream().anyMatch(a -> porRegla(a, decimales));
            insumos = impreso.apus().stream()
                    .flatMap(a -> a.bloques().stream())
                    .flatMap(b -> b.filas().stream())
                    .anyMatch(f -> masDeDos(f.detalle().precioEfectivo()));
        } else {
            regla = snapshot.capitulos().stream().anyMatch(AvisoDecimales::porRegla);
        }
        var avisos = new ArrayList<Detalle>();
        if (regla) avisos.add(POR_REGLA);
        if (insumos) avisos.add(POR_INSUMOS);
        return avisos;
    }

    /** El presupuesto imprime enteros el precio, el total de cada rubro y el de cada capítulo. */
    private static boolean porRegla(SnapshotDocumento.Capitulo c) {
        return masDeDos(c.total())
                || c.rubros().stream().anyMatch(r -> masDeDos(r.precioUnitario()) || masDeDos(r.precioTotal()))
                || c.hijos().stream().anyMatch(AvisoDecimales::porRegla);
    }

    private static boolean porRegla(ApuDocumentoProyeccion.Analisis apu, Decimales d) {
        for (var bloque : apu.bloques()) {
            // Solo equipo y mano de obra tienen columna de costo hora.
            boolean porHora = bloque.tipo() == SeccionTipo.EQUIPO || bloque.tipo() == SeccionTipo.MANO_OBRA;
            for (var fila : bloque.filas())
                if (porHora && masDeDos(fila.costoHora()) || d.masDeDos(fila.costo(), d.fila())) return true;
            if (bloque.mostrarSubtotal() && d.masDeDos(bloque.subtotal(), d.subtotal())) return true;
        }
        var pie = apu.pie();
        return pie.subtotales().stream().anyMatch(s -> d.masDeDos(s.valor(), d.subtotal()))
                || d.masDeDos(pie.costoDirecto(), d.costoDirecto())
                || d.masDeDos(pie.costoIndirecto(), d.costoIndirecto())
                || d.masDeDos(pie.costoTotal(), d.costoTotal())
                || d.masDeDos(pie.valorOfertado(), d.precioUnitario());
    }

    private static boolean masDeDos(BigDecimal valor) {
        return valor != null && valor.stripTrailingZeros().scale() > 2;
    }

    /** Con cuántos decimales imprime Documentos cada importe del APU: lo mismo que su {@code DecimalesApu}. */
    private record Decimales(
            int minimo,
            Integer fila,
            Integer subtotal,
            Integer costoDirecto,
            Integer costoIndirecto,
            Integer costoTotal,
            Integer precioUnitario) {

        static Decimales de(ReglaRedondeo r, int minimo) {
            Integer subtotal = r.subtotales() == null ? r.costoFila() : r.subtotales();
            Integer directo = r.costoDirecto() == null ? subtotal : r.costoDirecto();
            Integer total = directo == null || r.costoIndirecto() == null
                    ? null
                    : Integer.valueOf(Math.max(directo, r.costoIndirecto()));
            return new Decimales(
                    minimo, r.costoFila(), subtotal, directo, r.costoIndirecto(), total, r.precioUnitario());
        }

        /** {@code null} = el paso no se redondea y se imprime entero. */
        boolean masDeDos(BigDecimal valor, Integer decimales) {
            return AvisoDecimales.masDeDos(
                    valor == null || decimales == null
                            ? valor
                            : valor.setScale(Math.max(decimales, minimo), RoundingMode.HALF_UP));
        }
    }
}
