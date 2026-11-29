package co.edu.udistrital.sga.model;

/**
 * Credenciales enviadas en el cuerpo JSON de POST /api/auth/login.
 */
public record LoginSolicitud(
        String nombreUsuario,
        String contrasena) {
}