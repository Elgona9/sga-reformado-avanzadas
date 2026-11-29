package co.edu.udistrital.sga.repository;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import co.edu.udistrital.sga.model.RegistroBitacora;

/**
 * Consulta de lectura sobre la tabla bitacora con filtros opcionales dinámicos.
 * Se usa LEFT JOIN con usuario porque id_usuario puede ser NULL en algunos registros.
 */
@Repository
public class BitacoraRepository {

    private static final RowMapper<RegistroBitacora> MAPEADOR = (rs, fila) -> new RegistroBitacora(
            rs.getLong("id_bitacora"),
            rs.getObject("id_usuario", Integer.class),
            rs.getString("nombre_usuario"),
            rs.getString("usuario"),
            rs.getString("accion"),
            rs.getString("entidad"),
            rs.getString("id_entidad"),
            rs.getString("datos_anteriores"),
            rs.getString("datos_nuevos"),
            rs.getObject("fecha_hora", OffsetDateTime.class),
            rs.getString("ip_origen"));

    private final JdbcTemplate jdbc;

    public BitacoraRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * Lista los registros de bitácora aplicando únicamente los filtros presentes
     * (WHERE dinámico para evitar parámetros nulos sin tipo en JdbcTemplate).
     */
    public List<RegistroBitacora> consultar(
            Integer idUsuario, String accion, LocalDate desde, LocalDate hasta) {

        StringBuilder sql = new StringBuilder(
                "SELECT b.id_bitacora, b.id_usuario, u.nombre_usuario, "
                + "CASE WHEN u.id_usuario IS NOT NULL THEN u.nombres || ' ' || u.apellidos END AS usuario, "
                + "b.accion, b.entidad, b.id_entidad, "
                + "b.datos_anteriores::text AS datos_anteriores, "
                + "b.datos_nuevos::text AS datos_nuevos, "
                + "b.fecha_hora, host(b.ip_origen) AS ip_origen "
                + "FROM bitacora b "
                + "LEFT JOIN usuario u ON u.id_usuario = b.id_usuario");

        List<String> condiciones = new ArrayList<>();
        List<Object> parametros = new ArrayList<>();

        if (idUsuario != null) {
            condiciones.add("b.id_usuario = ?");
            parametros.add(idUsuario);
        }
        if (accion != null && !accion.isBlank()) {
            condiciones.add("UPPER(b.accion) = UPPER(?)");
            parametros.add(accion.trim());
        }
        if (desde != null) {
            condiciones.add("b.fecha_hora::date >= ?");
            parametros.add(desde);
        }
        if (hasta != null) {
            condiciones.add("b.fecha_hora::date <= ?");
            parametros.add(hasta);
        }

        if (!condiciones.isEmpty()) {
            sql.append(" WHERE ").append(String.join(" AND ", condiciones));
        }
        sql.append(" ORDER BY b.fecha_hora DESC, b.id_bitacora DESC");

        return jdbc.query(sql.toString(), MAPEADOR, parametros.toArray());
    }
}