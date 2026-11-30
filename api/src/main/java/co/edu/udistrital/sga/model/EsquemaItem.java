package co.edu.udistrital.sga.model;

import java.math.BigDecimal;

/**
 * Un componente del esquema de evaluacion de un grupo: el tipo de evaluacion y
 * el porcentaje que aporta a la nota final. Es de solo lectura.
 */
public record EsquemaItem(
        Integer idTipoEvaluacion,
        String tipoEvaluacion,
        BigDecimal porcentaje) {
}