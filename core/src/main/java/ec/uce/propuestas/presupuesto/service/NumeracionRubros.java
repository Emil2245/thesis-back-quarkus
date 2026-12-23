package ec.uce.propuestas.presupuesto.service;

import ec.uce.propuestas.common.ItemJerarquico;
import ec.uce.propuestas.presupuesto.entity.Capitulo;
import ec.uce.propuestas.presupuesto.entity.Rubro;
import ec.uce.propuestas.presupuesto.repository.CapituloRepository;
import ec.uce.propuestas.presupuesto.repository.RubroRepository;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

/**
 * Plan 049 — único sitio que calcula el {@code item} de un rubro.
 *
 * <p>Los rubros directos de un capítulo continúan la numeración de sus subcapítulos directos: con dos
 * subcapítulos («1.1» y «1.2») el primer rubro es «1.3». Sin subcapítulos empiezan en «1.1».
 *
 * <p>Renumerar conserva el orden que tenían los rubros (ítem en orden natural y, si empatan, id), solo
 * escribe los que cambian y no recalcula precios. Trabaja sobre entidades gestionadas dentro de la
 * transacción de quien llama. {@code rubro.item} no tiene restricción UNIQUE, así que basta una pasada.
 */
@ApplicationScoped
public class NumeracionRubros {

    private static final Comparator<Rubro> ORDEN =
            Comparator.comparing((Rubro r) -> r.item, ItemJerarquico.ORDEN).thenComparing(r -> r.id);

    @Inject
    CapituloRepository capituloRepository;

    @Inject
    RubroRepository rubroRepository;

    /** Renumera los rubros directos del capítulo y devuelve el ítem que le toca al siguiente. */
    public String renumerarYSiguiente(Capitulo capitulo) {
        return renumerarYSiguientes(capitulo, 1).getFirst();
    }

    /** Igual, con los ítems de los {@code cuantos} rubros que se van a añadir. */
    public List<String> renumerarYSiguientes(Capitulo capitulo, int cuantos) {
        int subcapitulos = (int) capituloRepository.count("parentId", capitulo.id);
        int rubros = renumerar(capitulo, subcapitulos, rubroRepository.listarPorCapitulo(capitulo.id));
        rubroRepository.flush();
        return IntStream.rangeClosed(1, cuantos)
                .mapToObj(n -> item(capitulo, subcapitulos, rubros + n))
                .toList();
    }

    /** Renumera los rubros de todos los capítulos del presupuesto. */
    public void renumerarPresupuesto(Long presupuestoId) {
        List<Capitulo> capitulos = capituloRepository.listarPorPresupuesto(presupuestoId);
        Map<Long, Long> subcapitulos = capitulos.stream()
                .map(c -> c.parentId)
                .filter(Objects::nonNull)
                .collect(Collectors.groupingBy(id -> id, Collectors.counting()));
        Map<Long, List<Rubro>> rubros = rubroRepository.listarPorPresupuesto(presupuestoId).stream()
                .collect(Collectors.groupingBy(r -> r.capituloId));
        for (Capitulo c : capitulos) {
            renumerar(c, subcapitulos.getOrDefault(c.id, 0L).intValue(), rubros.getOrDefault(c.id, List.of()));
        }
        rubroRepository.flush();
    }

    private static int renumerar(Capitulo capitulo, int subcapitulos, List<Rubro> rubros) {
        List<Rubro> enOrden = rubros.stream().sorted(ORDEN).toList();
        for (int i = 0; i < enOrden.size(); i++) {
            enOrden.get(i).item = item(capitulo, subcapitulos, i + 1);
        }
        return enOrden.size();
    }

    private static String item(Capitulo capitulo, int subcapitulos, int posicion) {
        return capitulo.item + "." + (subcapitulos + posicion);
    }
}
