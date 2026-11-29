package co.edu.udistrital.sga.model;

/**
 * Representación de lectura de un docente (unión de docente, usuario y departamento).
 * Nunca expone la contraseña ni el documento cifrado.
 */
public record Docente(
        Integer id,
        Integer idUsuario,
        String nombres,
        String apellidos,
        String correoInstitucional,
        String nombreUsuario,
        String estado,
        String telefono,
        String correoContacto,
        Integer idDepartamento,
        String departamento) {
}