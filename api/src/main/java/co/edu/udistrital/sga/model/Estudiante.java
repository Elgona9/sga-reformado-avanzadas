package co.edu.udistrital.sga.model;

/**
 * Representación de lectura de un estudiante (unión de estudiante, usuario y programa).
 * Nunca expone la contraseña ni el documento cifrado.
 */
public record Estudiante(
        Integer id,
        Integer idUsuario,
        String codigo,
        String nombres,
        String apellidos,
        String correoInstitucional,
        String nombreUsuario,
        String estado,
        String telefono,
        String correoContacto,
        Integer idPrograma,
        String programa,
        Integer semestreActual) {
}