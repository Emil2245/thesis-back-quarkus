package ec.uce.propuestas.insumo.service;

import ec.uce.propuestas.apu.repository.ApuRepository;
import ec.uce.propuestas.common.GlobalExceptionMapper;
import ec.uce.propuestas.common.LimitesNumericos;
import ec.uce.propuestas.common.ProblemaException;
import ec.uce.propuestas.insumo.dto.ErrorFila;
import ec.uce.propuestas.insumo.dto.ImportResultadoResponse;
import ec.uce.propuestas.insumo.dto.InsumoCrearRequest;
import ec.uce.propuestas.insumo.dto.InsumoEditarRequest;
import ec.uce.propuestas.insumo.entity.BaseInsumos;
import ec.uce.propuestas.insumo.entity.Insumo;
import ec.uce.propuestas.insumo.entity.TipoBase;
import ec.uce.propuestas.insumo.repository.BaseInsumosRepository;
import ec.uce.propuestas.insumo.repository.InsumoRepository;
import ec.uce.propuestas.insumo.service.importacion.CsvInsumoParser;
import ec.uce.propuestas.insumo.service.importacion.FilaInsumo;
import ec.uce.propuestas.proyecto.entity.Proyecto;
import ec.uce.propuestas.proyecto.repository.ProyectoRepository;
import ec.uce.propuestas.recalculo.RecalculoService;
import ec.uce.propuestas.usuario.audit.EventoLogActividad;
import ec.uce.propuestas.usuario.audit.service.LogActividadService;
import io.quarkus.narayana.jta.QuarkusTransaction;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.persistence.PersistenceException;
import jakarta.transaction.Transactional;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import org.jboss.logging.Logger;

/**
 * Importación masiva de insumos desde CSV (P-15). El parser es puro
 * ({@link CsvInsumoParser}); aquí se aplican las reglas de negocio (D-06) y
 * se upsertea contra la base destino.
 */
@ApplicationScoped
public class ImportacionInsumoService {

    private static final Logger LOG = Logger.getLogger(ImportacionInsumoService.class);
    private static final int FILAS_EN_EL_MENSAJE = 10;

    @Inject
    InsumoCrudService crud;

    @Inject
    RecalculoService recalculoService;

    @Inject
    InsumoRepository insumoRepository;

    @Inject
    ApuRepository apuRepository;

    @Inject
    BaseInsumosRepository baseInsumosRepository;

    @Inject
    ProyectoRepository proyectoRepository;

    @Inject
    LogActividadService logActividadService;

    /** Lee el CSV; un archivo ilegible es un 400 con el motivo del parser. */
    public static List<FilaInsumo> leerFilas(byte[] contenido) {
        try {
            return CsvInsumoParser.parse(contenido);
        } catch (IllegalArgumentException e) {
            throw ProblemaException.validacion(e.getMessage());
        }
    }

    @Transactional
    public ImportResultadoResponse importarCsv(Long baseId, byte[] contenido) {
        List<FilaInsumo> filas = leerFilas(contenido);
        // Antes de leer ningún insumo: los que quedan en la sesión se usan después para recalcular los APU.
        BaseInsumos base = baseInsumosRepository.findById(baseId);
        if (base != null && base.tipo == TipoBase.PROYECTO && base.proyectoId != null) {
            apuRepository.lockProyectoCi(base.proyectoId);
        }
        int creados = 0;
        int actualizados = 0;
        int sinCambios = 0;
        List<ErrorFila> errores = new ArrayList<>();
        List<Long> cambiados = new ArrayList<>();
        List<Integer> filasCambiadas = new ArrayList<>();
        int num = 1;
        for (FilaInsumo f : filas) {
            num++;
            if (!f.valida()) {
                errores.add(new ErrorFila(num, f.errorCampo(), f.errorMensaje()));
                continue;
            }
            try {
                Optional<Insumo> existente = insumoRepository.findByBaseYcodigo(baseId, f.codigo());
                if (existente.isEmpty()) {
                    crud.crearDesdeImportacion(
                            baseId,
                            new InsumoCrearRequest(
                                    f.codigo(), f.tipo(), f.descripcion(), f.unidad(), f.precioUnitario()));
                    creados++;
                    continue;
                }
                Insumo e = existente.get();
                if (e.tipo != f.tipo()) {
                    errores.add(new ErrorFila(num, "tipo", "El código existe con otro tipo"));
                } else if (e.descripcion.equals(f.descripcion())
                        && e.unidad.equals(f.unidad())
                        && e.precioUnitario.compareTo(f.precioUnitario()) == 0) {
                    sinCambios++;
                } else {
                    crud.actualizarDesdeImportacion(
                            baseId,
                            e.publicId,
                            new InsumoEditarRequest(f.descripcion(), f.unidad(), f.precioUnitario()));
                    cambiados.add(e.id);
                    filasCambiadas.add(num);
                    actualizados++;
                }
            } catch (ProblemaException e) {
                // Con la transacción anulada no se guardaría ninguna fila.
                if (QuarkusTransaction.isRollbackOnly()) {
                    throw ProblemaException.validacion(
                            "No se importó ninguna fila: la fila " + num + " no se pudo guardar. " + e.getMessage());
                }
                errores.add(new ErrorFila(num, "general", e.getMessage()));
            } catch (PersistenceException e) {
                if (GlobalExceptionMapper.esOperacionSimultanea(e)) throw e;
                // La transacción quedó abortada: seguir informaría filas que no se guardan.
                LOG.error("Importación CSV: la base rechazó una fila", e);
                throw ProblemaException.validacion(
                        "No se importó ninguna fila: la fila " + num + " tiene un valor que no se puede guardar");
            }
        }
        recalcular(cambiados, filasCambiadas);
        ImportResultadoResponse resultado = new ImportResultadoResponse(creados, actualizados, sinCambios, errores);
        emitirSiBaseProyecto(baseId, resultado);
        return resultado;
    }

    /** Una sola vez al final: hacerlo por fila multiplica el trabajo por el número de filas. */
    private void recalcular(List<Long> insumos, List<Integer> filas) {
        if (insumos.isEmpty()) return;
        try {
            recalculoService.recalcularInsumos(insumos);
            insumoRepository.flush();
        } catch (ProblemaException e) {
            throw noSeRecalculo(filas, e.getMessage());
        } catch (PersistenceException e) {
            if (!GlobalExceptionMapper.esImporteQueNoCabe(e)) throw e;
            throw noSeRecalculo(filas, LimitesNumericos.MENSAJE_IMPORTE);
        }
    }

    /** El fallo es de un APU o de un total, así que solo se sabe qué filas cambiaron algo. */
    private static ProblemaException noSeRecalculo(List<Integer> filas, String motivo) {
        String cuales;
        if (filas.size() == 1) {
            cuales = "la fila " + filas.getFirst() + " cambia un insumo";
        } else {
            cuales = "las filas "
                    + filas.stream()
                            .limit(FILAS_EN_EL_MENSAJE)
                            .map(String::valueOf)
                            .collect(Collectors.joining(", "));
            int resto = filas.size() - FILAS_EN_EL_MENSAJE;
            cuales += (resto > 0 ? " y " + resto + " más" : "") + " cambian insumos";
        }
        return ProblemaException.validacion("No se importó ninguna fila: " + cuales
                + " y no se pudieron recalcular los APU que los usan. " + motivo);
    }

    private void emitirSiBaseProyecto(Long baseId, ImportResultadoResponse resultado) {
        BaseInsumos base = baseInsumosRepository.findById(baseId);
        if (base == null || base.tipo != TipoBase.PROYECTO || base.proyectoId == null) {
            return;
        }
        Proyecto proyecto = proyectoRepository.findById(base.proyectoId);
        Long usuarioId = proyecto == null ? null : proyecto.usuarioId;
        logActividadService.emitir(
                usuarioId,
                EventoLogActividad.INSUMOS_IMPORT_CSV,
                "base_insumos",
                base.publicId,
                Map.of(
                        "creados", resultado.creados(),
                        "actualizados", resultado.actualizados(),
                        "errores", resultado.errores().size()));
    }
}
