package ec.uce.propuestas.plantilla.service;

import ec.uce.propuestas.insumo.entity.Insumo;
import ec.uce.propuestas.insumo.service.CodigoDerivado;
import ec.uce.propuestas.insumo.service.IdentidadInsumo;
import ec.uce.propuestas.proyecto.entity.Proyecto;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Los insumos del proyecto mientras se aplica una plantilla (plan 053). Se leen una vez y aquí se añaden los
 * que se van copiando, para no consultar la base en cada fila.
 *
 * <p>Una copia recién hecha se encuentra por su código, pero no por identidad: si el catálogo tiene el mismo
 * insumo con dos códigos y dos precios, la plantilla que usa los dos debe seguir usando los dos.
 */
public final class InsumosDelProyecto {

    private final Proyecto proyecto;
    private final List<Insumo> deAntes;
    private final Map<String, List<Insumo>> porRaiz = new HashMap<>();
    private Map<IdentidadInsumo, List<Insumo>> porIdentidad;

    InsumosDelProyecto(Proyecto proyecto, List<Insumo> insumos) {
        this.proyecto = proyecto;
        this.deAntes = insumos;
        insumos.forEach(this::agregar);
    }

    Proyecto proyecto() {
        return proyecto;
    }

    void agregar(Insumo insumo) {
        List<Insumo> misma = porRaiz.computeIfAbsent(CodigoDerivado.raiz(insumo.codigo), r -> new ArrayList<>());
        if (!misma.contains(insumo)) misma.add(insumo);
    }

    Optional<Insumo> conCodigo(String codigo) {
        return conMismaRaiz(codigo).filter(i -> i.codigo.equals(codigo)).findFirst();
    }

    /** Códigos derivados entre sí: {@code EQ-0001} y {@code EQ-0001 (2)}. */
    Stream<Insumo> conMismaRaiz(String codigo) {
        return porRaiz.getOrDefault(CodigoDerivado.raiz(codigo), List.of()).stream();
    }

    /** El insumo que ya estaba con cualquier código. Vacío si hay varios: pueden tener precios distintos. */
    Optional<Insumo> unicoDeAntes(IdentidadInsumo buscado) {
        if (porIdentidad == null) {
            porIdentidad = deAntes.stream().collect(Collectors.groupingBy(IdentidadInsumo::de));
        }
        List<Insumo> iguales = porIdentidad.getOrDefault(buscado, List.of());
        return iguales.size() == 1 ? Optional.of(iguales.getFirst()) : Optional.empty();
    }
}
