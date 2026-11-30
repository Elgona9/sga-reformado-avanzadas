package co.edu.udistrital.sga.model;

import java.time.LocalDateTime;

/** Inscripcion de un estudiante en un grupo, con los datos legibles de cada lado del vinculo. */
public record Inscripcion(
        Integer idInscripcion,
        Integer idEstudiante,
        String estudianteCodigo,
        String estudianteNombre,
        Integer idGrupo,
        String asignaturaCodigo,
        String asignaturaNombre,
        Integer grupoNumero,
        String periodoCodigo,
        LocalDateTime fechaInscripcion,
        String estado) {
}