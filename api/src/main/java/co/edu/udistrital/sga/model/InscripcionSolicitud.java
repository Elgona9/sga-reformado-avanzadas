package co.edu.udistrital.sga.model;

/** Cuerpo del POST /api/inscripciones: a quien se inscribe y en que grupo. */
public record InscripcionSolicitud(Integer idEstudiante, Integer idGrupo) {
}