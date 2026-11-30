package co.edu.udistrital.sga.model;

import java.time.LocalTime;

/** Un bloque del horario personal de un estudiante (fila de vw_horario_estudiante). */
public record HorarioEstudiante(
        Integer idEstudiante,
        String codigoEstudiante,
        String estudiante,
        Integer idInscripcion,
        Integer idHorario,
        Integer idGrupo,
        String asignaturaCodigo,
        String asignaturaNombre,
        Integer numero,
        String periodoCodigo,
        String docente,
        String espacioCodigo,
        Integer diaSemana,
        String dia,
        LocalTime horaInicio,
        LocalTime horaFin) {
}