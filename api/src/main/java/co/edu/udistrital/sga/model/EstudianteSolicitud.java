package co.edu.udistrital.sga.model;

/**
 * Cuerpo JSON recibido en POST y PUT de /api/estudiantes.
 * En POST son obligatorios documento y contrasena; en PUT son opcionales
 * (si se omiten, se conservan los valores actuales en la base de datos).
 */
public record EstudianteSolicitud(
        String documento,
        String nombres,
        String apellidos,
        String correoInstitucional,
        String nombreUsuario,
        String contrasena,
        String estado,
        String telefono,
        String correoContacto,
        String codigo,
        Integer idPrograma,
        Integer semestreActual) {
}