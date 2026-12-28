package ec.uce.propuestas.insumo.service;

import ec.uce.propuestas.insumo.entity.Insumo;
import ec.uce.propuestas.insumo.repository.InsumoRepository;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;

/** Plan 061 — pone a los insumos de un proyecto el precio que tiene ahora el central del que se copiaron. */
@ApplicationScoped
public class PreciosVigentesService {

    /**
     * @param cambiados insumos cuyo precio es ahora otro
     * @param sinCentral insumos que conservan el suyo: no están enlazados, o el central está en una base archivada
     *     o cambió de tipo o de unidad
     */
    public record Resultado(int cambiados, int sinCentral) {}

    @Inject
    InsumoRepository insumoRepository;

    /**
     * El precio llega con su fecha. No toca el código ni la descripción, y no recalcula: eso le toca a quien llama,
     * si algún precio cambió. Todos los precios salen de una sola consulta: si alguien cambia la base central a la
     * vez, el proyecto se queda con los de antes o con los de después, nunca con una mezcla.
     */
    @Transactional
    public Resultado aplicar(Long proyectoId) {
        int cambiados = 0;
        int sinCentral = 0;
        for (Object[] par : insumoRepository.listarDeProyectoConSuCentral(proyectoId)) {
            Insumo insumo = (Insumo) par[0];
            Insumo central = (Insumo) par[1];
            if (central == null || !IdentidadInsumo.de(insumo).mismoTipoYUnidad(central)) {
                sinCentral++;
                continue;
            }
            if (insumo.precioUnitario.compareTo(central.precioUnitario) != 0) cambiados++;
            insumo.precioUnitario = central.precioUnitario;
            insumo.updatedAt = central.updatedAt;
        }
        insumoRepository.flush();
        return new Resultado(cambiados, sinCentral);
    }
}
