package ec.uce.propuestas.common;

import jakarta.persistence.EntityManager;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Cómo se copia una tabla con un {@code INSERT … SELECT} (planes 054 y 055). Declara todas sus columnas, así
 * que una prueba puede compararlas con las de la base y fallar si una migración añade una.
 *
 * @param copiadas columnas que pasan tal cual
 * @param asignadas columnas que cambian en la copia, con su expresión SQL
 * @param sinCopiar columnas que se quedan con el valor por defecto de la base
 * @param desde de dónde salen las filas; {@code o} es la fila que se copia
 */
public record TablaCopiada(
        String nombre, List<String> copiadas, Map<String, String> asignadas, Set<String> sinCopiar, String desde) {

    /** Si la tabla tiene id, las filas entran en ese orden: conserva el desempate de quienes ordenan por él. */
    public String sql() {
        String columnas =
                Stream.concat(asignadas.keySet().stream(), copiadas.stream()).collect(Collectors.joining(", "));
        String valores = Stream.concat(
                        asignadas.values().stream(), copiadas.stream().map(c -> "o." + c))
                .collect(Collectors.joining(", "));
        return "insert into " + nombre + " (" + columnas + ") select " + valores + " from " + desde
                + (sinCopiar.contains("id") ? " order by o.id" : "");
    }

    /** La misma tabla con una columna que deja de copiarse tal cual. */
    public TablaCopiada asignando(String columna, String expresion) {
        Map<String, String> todas = new TreeMap<>(asignadas);
        todas.put(columna, expresion);
        return new TablaCopiada(
                nombre, copiadas.stream().filter(c -> !c.equals(columna)).toList(), todas, sinCopiar, desde);
    }

    /** La misma tabla, solo con las filas que además cumplen esa condición. */
    public TablaCopiada soloSi(String condicion) {
        return new TablaCopiada(nombre, copiadas, asignadas, sinCopiar, desde + " and " + condicion);
    }

    public void copiar(EntityManager em, Long origen, Long nuevo) {
        ejecutar(em, sql(), origen, nuevo);
    }

    public static void ejecutar(EntityManager em, String sql, Long origen, Long nuevo) {
        em.createNativeQuery(sql)
                .setParameter("origen", origen)
                .setParameter("nuevo", nuevo)
                .executeUpdate();
    }
}
