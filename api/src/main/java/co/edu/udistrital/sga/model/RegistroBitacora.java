package co.edu.udistrital.sga.model;

import java.time.OffsetDateTime;

/**
 * Fila de la tabla bitacora enriquecida con los datos del usuario responsable (si existe).
 * datosAnteriores y datosNuevos se entregan como texto JSON tal como los guarda PostgreSQL.
 */
public record RegistroBitacora(
        Long id,
        Integer idUsuario,
        String nombreUsuario,
        String usuario,
        String accion,
        String entidad,
        String idEntidad,
        String datosAnteriores,
        String datosNuevos,
        OffsetDateTime fechaHora,
        String ipOrigen) {
}