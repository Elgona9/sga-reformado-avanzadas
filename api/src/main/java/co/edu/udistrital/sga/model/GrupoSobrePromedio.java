package co.edu.udistrital.sga.model;

/**
 * Resultado de la subconsulta correlacionada (R5): grupo cuyo total de
 * estudiantes inscritos supera el promedio de inscritos de su periodo.
 */
public record GrupoSobrePromedio(
        Integer idGrupo,
        String asignaturaCodigo,
        String asignaturaNombre,
        Integer numero,
        Integer idPeriodo,
        String periodoCodigo,
        String docente,
        String estado,
        Integer cupoMaximo,
        Integer inscritos,
        Double promedioPeriodo) {
}