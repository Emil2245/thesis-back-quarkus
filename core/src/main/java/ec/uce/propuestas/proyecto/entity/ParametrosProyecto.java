package ec.uce.propuestas.proyecto.entity;

import ec.uce.propuestas.common.PorcentajeConverter;
import ec.uce.propuestas.motor.ParametrosCalculo;
import ec.uce.propuestas.motor.PerfilRedondeo;
import ec.uce.propuestas.motor.ReglaRedondeo;
import io.quarkus.hibernate.orm.panache.PanacheEntityBase;
import jakarta.persistence.*;
import jakarta.persistence.Convert;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity
@Table(name = "parametros_proyecto")
public class ParametrosProyecto extends PanacheEntityBase {

    @Id
    @Column(name = "proyecto_id", nullable = false)
    public Long proyectoId;

    @Convert(converter = PorcentajeConverter.class)
    @Column(name = "porcentaje_herramienta_menor", nullable = false, precision = 7, scale = 6)
    public BigDecimal porcentajeHerramientaMenor = new BigDecimal("0.0500");

    @Convert(converter = PorcentajeConverter.class)
    @Column(name = "porcentaje_indirecto", precision = 7, scale = 6)
    public BigDecimal porcentajeIndirecto;

    @Column(name = "ci_individual_habilitado", nullable = false)
    public boolean ciIndividualHabilitado;

    @Column(nullable = false, precision = 5, scale = 4)
    public BigDecimal iva = new BigDecimal("0.1500");

    @Column(nullable = false, length = 10)
    public String moneda = "USD";

    @Column(name = "mostrar_secciones_vacias", nullable = false)
    public boolean mostrarSeccionesVacias = true;

    @Column(name = "sufijos_seccion_activos", nullable = false)
    public boolean sufijosSeccionActivos = true;

    @Column(name = "mostrar_subtotales_seccion", nullable = false)
    public boolean mostrarSubtotalesSeccion = true;

    @Column(name = "mostrar_subtotales_pie", nullable = false)
    public boolean mostrarSubtotalesPie = false;

    @Column(name = "mostrar_nombre_proyecto_header", nullable = false)
    public boolean mostrarNombreProyectoHeader = false;

    @Column(name = "enumerar_apus", nullable = false)
    public boolean enumerarApus = false;

    @Column(name = "mensaje_footer", nullable = false)
    public String mensajeFooter = "Este precio no incluye IVA";

    @Enumerated(EnumType.STRING)
    @Column(name = "modo_codigo_rubro", nullable = false, length = 12)
    public ModoCodigoRubro modoCodigoRubro = ModoCodigoRubro.AUTOGENERADO;

    // Decimales de cada paso del cálculo; null = sin redondear (plan 048). Se leen con reglaRedondeo().
    @JdbcTypeCode(SqlTypes.SMALLINT)
    @Column(name = "redondeo_costo_hora")
    Integer redondeoCostoHora;

    @JdbcTypeCode(SqlTypes.SMALLINT)
    @Column(name = "redondeo_costo_fila")
    Integer redondeoCostoFila;

    @JdbcTypeCode(SqlTypes.SMALLINT)
    @Column(name = "redondeo_subtotales")
    Integer redondeoSubtotales;

    @JdbcTypeCode(SqlTypes.SMALLINT)
    @Column(name = "redondeo_costo_directo")
    Integer redondeoCostoDirecto;

    @JdbcTypeCode(SqlTypes.SMALLINT)
    @Column(name = "redondeo_costo_indirecto")
    Integer redondeoCostoIndirecto;

    @JdbcTypeCode(SqlTypes.SMALLINT)
    @Column(name = "redondeo_precio_unitario", nullable = false)
    Integer redondeoPrecioUnitario;

    @JdbcTypeCode(SqlTypes.SMALLINT)
    @Column(name = "redondeo_renglon")
    Integer redondeoRenglon;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "redondeo_empates", nullable = false, length = 9)
    RoundingMode redondeoEmpates;

    @Column(name = "updated_at", nullable = false)
    public Instant updatedAt;

    public ParametrosProyecto() {
        aplicarReglaRedondeo(PerfilRedondeo.POR_DEFECTO.regla());
    }

    public ReglaRedondeo reglaRedondeo() {
        return new ReglaRedondeo(
                redondeoCostoHora,
                redondeoCostoFila,
                redondeoSubtotales,
                redondeoCostoDirecto,
                redondeoCostoIndirecto,
                redondeoPrecioUnitario,
                redondeoRenglon,
                redondeoEmpates);
    }

    public void aplicarReglaRedondeo(ReglaRedondeo regla) {
        redondeoCostoHora = regla.costoHora();
        redondeoCostoFila = regla.costoFila();
        redondeoSubtotales = regla.subtotales();
        redondeoCostoDirecto = regla.costoDirecto();
        redondeoCostoIndirecto = regla.costoIndirecto();
        redondeoPrecioUnitario = regla.precioUnitario();
        redondeoRenglon = regla.renglon();
        redondeoEmpates = regla.empates();
    }

    /** Único paso de estos parámetros al motor: todas las rutas de cálculo usan la misma regla. */
    public ParametrosCalculo paraMotor() {
        return new ParametrosCalculo(porcentajeHerramientaMenor, porcentajeIndirecto, reglaRedondeo());
    }

    @jakarta.persistence.PrePersist
    @jakarta.persistence.PreUpdate
    void onWrite() {
        updatedAt = Instant.now();
    }
}
