package co.edu.udistrital.sga.repository;

import java.time.OffsetDateTime;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import co.edu.udistrital.sga.model.UsuarioAutenticado;

/**
 * Invoca la función almacenada fn_autenticar_usuario en PostgreSQL.
 */
@Repository
public class AuthRepository {

    private static final RowMapper<UsuarioAutenticado> MAPEADOR = (rs, fila) -> new UsuarioAutenticado(
            rs.getInt("id_usuario"),
            rs.getString("nombre_completo"),
            rs.getString("rol"),
            rs.getObject("ultimo_acceso", OffsetDateTime.class));

    private final JdbcTemplate jdbc;

    public AuthRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * Ejecuta fn_autenticar_usuario(nombre_usuario, contrasena).
     * Se anota con @Transactional porque la función actualiza usuario.ultimo_acceso.
     * Si las credenciales fallan o la cuenta no está activa, PostgreSQL lanza
     * RAISE EXCEPTION (SQLState P0001) y ManejadorErrores responde 400 con el mensaje.
     */
    @Transactional
    public UsuarioAutenticado autenticar(String nombreUsuario, String contrasena) {
        return jdbc.queryForObject(
                "SELECT id_usuario, nombre_completo, rol, ultimo_acceso "
                        + "FROM fn_autenticar_usuario(?, ?)",
                MAPEADOR,
                nombreUsuario, contrasena);
    }
}