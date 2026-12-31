package ec.uce.propuestas.plantilla.service;

import ec.uce.propuestas.insumo.entity.Insumo;
import ec.uce.propuestas.insumo.service.CodigoDerivado;
import ec.uce.propuestas.insumo.service.IdentidadInsumo;
import ec.uce.propuestas.insumo.service.ResolverInsumoProyectoService;
import ec.uce.propuestas.proyecto.entity.Proyecto;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Los insumos del proyecto mientras se aplican plantillas, y los que se les parecen en las demás bases (planes
 * 053 y 055). Se leen una vez; aquí se añaden los que se van copiando, para no consultar la base en cada fila.
 *
 * <p>Una copia recién hecha se encuentra por su código, pero no por identidad: si el catálogo tiene el mismo
 * insumo con dos códigos y dos precios, la plantilla que usa los dos debe seguir usando los dos.
 */
public final class InsumosDelProyecto {

    private final Proyecto proyecto;
    private final List<Insumo> deAntes;
    private final List<Insumo> copiados = new ArrayList<>();
    private final Map<String, List<Insumo>> porRaiz;
    private final Map<String, List<Insumo>> deOtrasBases;
    private final Centrales centrales;
    private Map<IdentidadInsumo, Insumo> unicosDeAntes;
    private Map<String, List<Insumo>> porCentral;

    /**
     * @param bases       ids de las bases CENTRAL activas
     * @param porId       los insumos centrales que nombran las plantillas o de los que se copió alguno del proyecto
     * @param porPublicId los mismos
     */
    private record Centrales(Set<Long> bases, Map<Long, Insumo> porId, Map<UUID, Insumo> porPublicId) {

        Centrales(Set<Long> bases, List<Insumo> insumos) {
            this(
                    bases,
                    insumos.stream().collect(Collectors.toMap(c -> c.id, c -> c)),
                    insumos.stream().collect(Collectors.toMap(c -> c.publicId, c -> c)));
        }

        /** El insumo central que es o del que se copió; nulo si no viene de ninguno. */
        Long idDe(Insumo origen) {
            return bases.contains(origen.baseId) ? origen.id : origen.insumoCentralId;
        }
    }

    /**
     * @param deOtrasBases      los de las bases CENTRAL y PERSONAL visibles, en el orden en que se buscan
     * @param basesCentrales    ids de las bases CENTRAL activas
     * @param centrales         los insumos centrales que nombran las plantillas o de los que se copió alguno del
     *                          proyecto, también los de una base archivada
     */
    InsumosDelProyecto(
            Proyecto proyecto,
            List<Insumo> insumos,
            List<Insumo> deOtrasBases,
            Set<Long> basesCentrales,
            List<Insumo> centrales) {
        this(proyecto, insumos, agrupar(deOtrasBases), new Centrales(basesCentrales, centrales));
    }

    private InsumosDelProyecto(
            Proyecto proyecto, List<Insumo> insumos, Map<String, List<Insumo>> deOtrasBases, Centrales centrales) {
        this.proyecto = proyecto;
        this.deAntes = insumos;
        this.porRaiz = agrupar(insumos);
        this.deOtrasBases = deOtrasBases;
        this.centrales = centrales;
    }

    private static Map<String, List<Insumo>> agrupar(List<Insumo> insumos) {
        return insumos.stream()
                .collect(Collectors.groupingBy(
                        i -> CodigoDerivado.raiz(i.codigo), HashMap::new, Collectors.toCollection(ArrayList::new)));
    }

    /** Para la plantilla siguiente del mismo lote: lo que copió esta ya está en el proyecto. */
    public InsumosDelProyecto paraLaSiguiente() {
        return new InsumosDelProyecto(
                proyecto, Stream.concat(deAntes.stream(), copiados.stream()).toList(), deOtrasBases, centrales);
    }

    Proyecto proyecto() {
        return proyecto;
    }

    /** Los copiados que faltan por guardar, también los de las plantillas anteriores del lote. */
    List<Insumo> sinGuardar() {
        return todos().filter(i -> i.id == null).toList();
    }

    /** Trae al proyecto un insumo de otra base. Queda sin guardar si el proyecto no lo tenía. */
    Insumo traer(Insumo origen) {
        Insumo usado = ResolverInsumoProyectoService.mismoOCopia(
                origen, centrales.idDe(origen), enlazadosCon(centrales.idDe(origen)), this::conCodigo);
        if (conCodigo(usado.codigo).isEmpty()) {
            copiados.add(usado);
            porRaiz.computeIfAbsent(CodigoDerivado.raiz(usado.codigo), r -> new ArrayList<>())
                    .add(usado);
        }
        return usado;
    }

    private List<Insumo> enlazadosCon(Long central) {
        return central == null
                ? List.of()
                : todos().filter(i -> central.equals(i.insumoCentralId)).toList();
    }

    private Stream<Insumo> todos() {
        return Stream.concat(deAntes.stream(), copiados.stream());
    }

    /** El insumo central que nombra una plantilla. Vacío si no nombra ninguno o si ya no existe. */
    Optional<Insumo> central(UUID publicId) {
        return Optional.ofNullable(publicId).map(centrales.porPublicId()::get);
    }

    /** Si se puede traer; los de una base central archivada, no. */
    boolean disponible(Insumo central) {
        return centrales.bases().contains(central.baseId);
    }

    /** Si se copió de otro insumo de la misma base central: aunque el texto sea igual, el documento los distingue. */
    boolean vieneDeOtroDeSuBase(Insumo insumo, Insumo central) {
        return IdentidadInsumo.deOtroDeLaMismaBase(centralDe(insumo), central);
    }

    /** El insumo que ya estaba y se copió de este central, si sigue siendo del mismo tipo y unidad. */
    Optional<Insumo> copiadoDe(Insumo central, String codigo) {
        IdentidadInsumo buscado = IdentidadInsumo.de(central);
        return porCentral().getOrDefault(CodigoDerivado.raiz(central.codigo), List.of()).stream()
                .filter(i -> central.id.equals(i.insumoCentralId) && buscado.mismoTipoYUnidad(i))
                .min(Comparator.comparing(i -> !i.codigo.equals(codigo)));
    }

    /**
     * Lo mismo para una plantilla que nombra al central por su texto. Se reconoce aunque el texto del
     * central se corrigiera después; no, si uno de los dos cambió de tipo o de unidad (plan 060).
     */
    Optional<Insumo> copiadoDelCentral(String codigo, IdentidadInsumo buscado) {
        return porCentral().getOrDefault(CodigoDerivado.raiz(codigo), List.of()).stream()
                .filter(i -> buscado.esDe(centralDe(i)) && buscado.mismoTipoYUnidad(i))
                .min(Comparator.comparing(i -> !i.codigo.equals(codigo)));
    }

    /** Los que ya estaban, por la raíz del código de su central. */
    private Map<String, List<Insumo>> porCentral() {
        if (porCentral == null) {
            porCentral = deAntes.stream()
                    .filter(i -> centrales.porId().containsKey(i.insumoCentralId))
                    .collect(Collectors.groupingBy(i -> CodigoDerivado.raiz(centralDe(i).codigo)));
        }
        return porCentral;
    }

    private Insumo centralDe(Insumo insumo) {
        return centrales.porId().get(insumo.insumoCentralId);
    }

    Optional<Insumo> conCodigo(String codigo) {
        return conMismaRaiz(codigo).filter(i -> i.codigo.equals(codigo)).findFirst();
    }

    /** Códigos derivados entre sí: {@code EQ-0001} y {@code EQ-0001 (2)}. */
    Stream<Insumo> conMismaRaiz(String codigo) {
        return porRaiz.getOrDefault(CodigoDerivado.raiz(codigo), List.of()).stream();
    }

    /** Lo mismo que {@link #conMismaRaiz}, en las demás bases. */
    Stream<Insumo> conMismaRaizEnOtrasBases(String codigo) {
        return deOtrasBases.getOrDefault(CodigoDerivado.raiz(codigo), List.of()).stream();
    }

    /** El insumo que ya estaba con cualquier código. Vacío si hay varios: pueden tener precios distintos. */
    Optional<Insumo> unicoDeAntes(IdentidadInsumo buscado) {
        if (unicosDeAntes == null) unicosDeAntes = IdentidadInsumo.unicos(deAntes);
        return Optional.ofNullable(unicosDeAntes.get(buscado));
    }
}
