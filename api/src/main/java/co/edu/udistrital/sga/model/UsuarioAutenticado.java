package co.edu.udistrital.sga.model;

import java.time.OffsetDateTime;

/**
 * Datos del usuario devueltos tras autenticarse con fn_autenticar_usuario.
 */
public record UsuarioAutenticado(
        Integer idUsuario,
        String nombreCompleto,
        String rol,
        OffsetDateTime ultimoAcceso) {
}