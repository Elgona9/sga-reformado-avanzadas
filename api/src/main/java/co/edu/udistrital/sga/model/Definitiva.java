package co.edu.udistrital.sga.model;

import java.math.BigDecimal;

/**
 * Definitiva ponderada de una inscripcion, armada sobre vw_definitiva_inscripcion
 * mas los datos del estudiante, grupo, asignatura y periodo. Es de solo lectura.
 *
 * promedioPonderado y definitiva pueden ser null (salen como null en el JSON):
 * promedioPonderado es null si aun no hay notas, y definitiva solo tiene valor
 * cuando se evaluo el 100 % del esquema.
 */
public record Definitiva(
        Integer idInscripcion,
        Integer idEstudiante,
        String codigoEstudiante,
        String estudiante,
        Integer idGrupo,
        Integer numeroGrupo,
        String periodo,
        String asignaturaCodigo,
        String asignaturaNombre,
        BigDecimal porcentajeEvaluado,
        BigDecimal notaAcumulada,
        BigDecimal promedioPonderado,
        BigDecimal definitiva) {
}