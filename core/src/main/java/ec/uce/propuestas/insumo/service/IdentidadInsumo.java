package ec.uce.propuestas.insumo.service;

import ec.uce.propuestas.insumo.entity.Insumo;
import ec.uce.propuestas.insumo.entity.TipoInsumo;
import java.text.Normalizer;
import java.util.Collection;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Lo que hace que dos insumos sean el mismo: tipo, descripción y unidad (plan 053). El código no basta,
 * porque cada proyecto numera los suyos y {@code EQ-0001} puede ser un martillo o una retroexcavadora.
 * No cuentan mayúsculas, tildes ni espacios repetidos; la eñe sí.
 */
public record IdentidadInsumo(TipoInsumo tipo, String descripcion, String unidad) {

    public IdentidadInsumo {
        descripcion = normalizar(descripcion);
        unidad = normalizar(unidad);
    }

    public static IdentidadInsumo de(Insumo insumo) {
        return new IdentidadInsumo(insumo.tipo, insumo.descripcion, insumo.unidad);
    }

    /** Cada insumo que no se repite en la lista. Los repetidos no están: pueden tener precios distintos. */
    public static Map<IdentidadInsumo, Insumo> unicos(Collection<Insumo> insumos) {
        return insumos.stream().collect(Collectors.groupingBy(IdentidadInsumo::de)).entrySet().stream()
                .filter(e -> e.getValue().size() == 1)
                .collect(Collectors.toMap(Map.Entry::getKey, e -> e.getValue().getFirst()));
    }

    /**
     * Dos insumos de una misma base central son distintos aunque tengan el mismo texto: el documento les puso otro
     * código, y a menudo otro precio (plan 062). Entre bases distintas sí es el mismo.
     *
     * @param uno  puede ser nulo, si el insumo del proyecto no viene de ninguno
     * @param otro lo mismo
     */
    public static boolean deOtroDeLaMismaBase(Insumo uno, Insumo otro) {
        return uno != null && otro != null && uno.baseId.equals(otro.baseId) && !uno.id.equals(otro.id);
    }

    public boolean esDe(Insumo insumo) {
        return equals(de(insumo));
    }

    /** Lo que debe seguir igual en un insumo del proyecto para reconocerlo por su enlace, aunque cambie el texto. */
    public boolean mismoTipoYUnidad(Insumo insumo) {
        IdentidadInsumo otro = de(insumo);
        return tipo == otro.tipo && unidad.equals(otro.unidad);
    }

    private static String normalizar(String texto) {
        return Normalizer.normalize(texto, Normalizer.Form.NFD)
                .replaceAll("(?<![nN])\\p{M}+", "")
                .replaceAll("[\\s\\u00A0]+", " ")
                .strip()
                .toLowerCase(Locale.ROOT);
    }
}
