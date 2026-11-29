package co.edu.udistrital.sga.repository;

import java.util.List;
import java.util.Optional;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import co.edu.udistrital.sga.model.Docente;
import co.edu.udistrital.sga.model.DocenteSolicitud;

/**
 * Acceso a las tablas docente y usuario con JdbcTemplate (SQL escrito a mano, sin ORM).
 * Las operaciones de escritura se ejecutan en una sola transacción para mantener
 * sincronizado el perfil docente con su cuenta en usuario.
 */
@Repository
public class DocenteRepository {

    // Clave de demostración usada en 02_datos.sql para cifrado y HMAC del documento.
    private static final String CLAVE_CIFRADO = "clave-demo-sga-2026";

    private static final String SELECT_BASE =
            "SELECT d.id_docente, d.id_usuario, "
            + "u.nombres, u.apellidos, u.correo_institucional, u.nombre_usuario, "
            + "u.estado, u.telefono, u.correo_contacto, "
            + "d.id_departamento, dep.nombre AS departamento "
            + "FROM docente d "
            + "JOIN usuario u ON u.id_usuario = d.id_usuario "
            + "JOIN departamento dep ON dep.id_departamento = d.id_departamento ";

    private static final RowMapper<Docente> MAPEADOR = (rs, fila) -> new Docente(
            rs.getInt("id_docente"),
            rs.getInt("id_usuario"),
            rs.getString("nombres"),
            rs.getString("apellidos"),
            rs.getString("correo_institucional"),
            rs.getString("nombre_usuario"),
            rs.getString("estado"),
            rs.getString("telefono"),
            rs.getString("correo_contacto"),
            rs.getInt("id_departamento"),
            rs.getString("departamento"));

    private final JdbcTemplate jdbc;

    public DocenteRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Lista todos los docentes ordenados por apellidos y nombres. */
    public List<Docente> listar() {
        return jdbc.query(SELECT_BASE + "ORDER BY u.apellidos, u.nombres", MAPEADOR);
    }

    /** Busca un docente por su id_docente. */
    public Optional<Docente> buscarPorId(int id) {
        return jdbc.query(SELECT_BASE + "WHERE d.id_docente = ?", MAPEADOR, id)
                .stream().findFirst();
    }

    /**
     * Crea primero la fila en usuario (con rol 'Docente', documento cifrado/hash y
     * contraseña con bcrypt) y luego el perfil en docente.
     * Si el segundo INSERT falla (p. ej. departamento inexistente), la transacción
     * revierte ambos cambios y no deja un usuario huérfano.
     */
    @Transactional
    public int crear(DocenteSolicitud s) {
        Integer idUsuario = jdbc.queryForObject(
                "INSERT INTO usuario ("
                        + "documento_hash, documento_cifrado, nombres, apellidos, "
                        + "correo_institucional, nombre_usuario, contrasena_hash, "
                        + "estado, id_rol, telefono, correo_contacto"
                        + ") VALUES ("
                        + "encode(hmac(CAST(? AS text), ?, 'sha256'), 'hex'), "
                        + "pgp_sym_encrypt(CAST(? AS text), ?), "
                        + "?, ?, ?, ?, crypt(CAST(? AS text), gen_salt('bf')), "
                        + "COALESCE(NULLIF(CAST(? AS text), ''), 'Activo'), "
                        + "(SELECT id_rol FROM rol WHERE nombre = 'Docente'), "
                        + "?, ?"
                        + ") RETURNING id_usuario",
                Integer.class,
                s.documento(), CLAVE_CIFRADO,
                s.documento(), CLAVE_CIFRADO,
                s.nombres(), s.apellidos(),
                s.correoInstitucional(), s.nombreUsuario(), s.contrasena(),
                s.estado(),
                s.telefono(), s.correoContacto());

        return jdbc.queryForObject(
                "INSERT INTO docente (id_usuario, id_departamento) "
                        + "VALUES (?, ?) RETURNING id_docente",
                Integer.class,
                idUsuario, s.idDepartamento());
    }

    /**
     * Actualiza los datos del usuario y del perfil docente en una sola transacción.
     * Solo actualiza contraseña o documento si vienen informados en la petición.
     *
     * @return true si el docente existía y se actualizó
     */
    @Transactional
    public boolean actualizar(int id, DocenteSolicitud s) {
        Optional<Integer> idUsuarioOpt = obtenerIdUsuario(id);
        if (idUsuarioOpt.isEmpty()) {
            return false;
        }
        int idUsuario = idUsuarioOpt.get();

        jdbc.update(
                "UPDATE usuario SET nombres = ?, apellidos = ?, correo_institucional = ?, "
                        + "nombre_usuario = ?, estado = COALESCE(NULLIF(CAST(? AS text), ''), estado), "
                        + "telefono = ?, correo_contacto = ? "
                        + "WHERE id_usuario = ?",
                s.nombres(), s.apellidos(), s.correoInstitucional(),
                s.nombreUsuario(), s.estado(),
                s.telefono(), s.correoContacto(),
                idUsuario);

        if (s.contrasena() != null && !s.contrasena().isBlank()) {
            jdbc.update(
                    "UPDATE usuario SET contrasena_hash = crypt(CAST(? AS text), gen_salt('bf')) "
                            + "WHERE id_usuario = ?",
                    s.contrasena(), idUsuario);
        }

        if (s.documento() != null && !s.documento().isBlank()) {
            jdbc.update(
                    "UPDATE usuario SET "
                            + "documento_hash = encode(hmac(CAST(? AS text), ?, 'sha256'), 'hex'), "
                            + "documento_cifrado = pgp_sym_encrypt(CAST(? AS text), ?) "
                            + "WHERE id_usuario = ?",
                    s.documento(), CLAVE_CIFRADO,
                    s.documento(), CLAVE_CIFRADO,
                    idUsuario);
        }

        jdbc.update(
                "UPDATE docente SET id_departamento = ? WHERE id_docente = ?",
                s.idDepartamento(), id);

        return true;
    }

    /**
     * Elimina el perfil docente y su cuenta asociada en usuario.
     * Si el docente tiene grupos asignados (FK ON DELETE RESTRICT) o registros en bitácora,
     * PostgreSQL rechaza el borrado (409 Conflict) y la transacción revierte todo.
     *
     * @return true si el docente existía y se eliminó
     */
    @Transactional
    public boolean eliminar(int id) {
        Optional<Integer> idUsuarioOpt = obtenerIdUsuario(id);
        if (idUsuarioOpt.isEmpty()) {
            return false;
        }
        jdbc.update("DELETE FROM docente WHERE id_docente = ?", id);
        jdbc.update("DELETE FROM usuario WHERE id_usuario = ?", idUsuarioOpt.get());
        return true;
    }

    /** Obtiene el id_usuario asociado a un id_docente. */
    private Optional<Integer> obtenerIdUsuario(int idDocente) {
        return jdbc.query(
                "SELECT id_usuario FROM docente WHERE id_docente = ?",
                (rs, fila) -> rs.getInt("id_usuario"),
                idDocente).stream().findFirst();
    }
}