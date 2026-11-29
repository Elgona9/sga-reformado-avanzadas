package co.edu.udistrital.sga.repository;

import java.util.List;
import java.util.Optional;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import co.edu.udistrital.sga.model.Estudiante;
import co.edu.udistrital.sga.model.EstudianteSolicitud;

/**
 * Acceso a las tablas estudiante y usuario con JdbcTemplate (SQL escrito a mano, sin ORM).
 * Las operaciones de escritura se ejecutan en una sola transacción para mantener
 * sincronizado el perfil de estudiante con su cuenta en usuario.
 */
@Repository
public class EstudianteRepository {

    // Clave de demostración usada en 02_datos.sql para cifrado y HMAC del documento.
    private static final String CLAVE_CIFRADO = "clave-demo-sga-2026";

    private static final String SELECT_BASE =
            "SELECT e.id_estudiante, e.id_usuario, e.codigo, "
            + "u.nombres, u.apellidos, u.correo_institucional, u.nombre_usuario, "
            + "u.estado, u.telefono, u.correo_contacto, "
            + "e.id_programa, p.nombre AS programa, e.semestre_actual "
            + "FROM estudiante e "
            + "JOIN usuario u ON u.id_usuario = e.id_usuario "
            + "JOIN programa p ON p.id_programa = e.id_programa ";

    private static final RowMapper<Estudiante> MAPEADOR = (rs, fila) -> new Estudiante(
            rs.getInt("id_estudiante"),
            rs.getInt("id_usuario"),
            rs.getString("codigo"),
            rs.getString("nombres"),
            rs.getString("apellidos"),
            rs.getString("correo_institucional"),
            rs.getString("nombre_usuario"),
            rs.getString("estado"),
            rs.getString("telefono"),
            rs.getString("correo_contacto"),
            rs.getInt("id_programa"),
            rs.getString("programa"),
            rs.getInt("semestre_actual"));

    private final JdbcTemplate jdbc;

    public EstudianteRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Lista todos los estudiantes ordenados por código estudiantil. */
    public List<Estudiante> listar() {
        return jdbc.query(SELECT_BASE + "ORDER BY e.codigo", MAPEADOR);
    }

    /** Busca un estudiante por su id_estudiante. */
    public Optional<Estudiante> buscarPorId(int id) {
        return jdbc.query(SELECT_BASE + "WHERE e.id_estudiante = ?", MAPEADOR, id)
                .stream().findFirst();
    }

    /**
     * Crea primero la fila en usuario (con rol 'Estudiante', documento cifrado/hash y
     * contraseña con bcrypt) y luego el perfil en estudiante.
     * Si el segundo INSERT falla (código repetido, formato inválido o programa inexistente),
     * la transacción revierte ambos cambios y no deja un usuario huérfano.
     */
    @Transactional
    public int crear(EstudianteSolicitud s) {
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
                        + "(SELECT id_rol FROM rol WHERE nombre = 'Estudiante'), "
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
                "INSERT INTO estudiante (id_usuario, codigo, id_programa, semestre_actual) "
                        + "VALUES (?, ?, ?, ?) RETURNING id_estudiante",
                Integer.class,
                idUsuario, s.codigo(), s.idPrograma(), s.semestreActual());
    }

    /**
     * Actualiza los datos del usuario y del perfil de estudiante en una sola transacción.
     * Solo actualiza contraseña o documento si vienen informados en la petición.
     *
     * @return true si el estudiante existía y se actualizó
     */
    @Transactional
    public boolean actualizar(int id, EstudianteSolicitud s) {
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
                "UPDATE estudiante SET codigo = ?, id_programa = ?, semestre_actual = ? "
                        + "WHERE id_estudiante = ?",
                s.codigo(), s.idPrograma(), s.semestreActual(), id);

        return true;
    }

    /**
     * Elimina el perfil de estudiante y su cuenta asociada en usuario.
     * Si el estudiante tiene inscripciones (FK ON DELETE RESTRICT) o registros en bitácora,
     * PostgreSQL rechaza el borrado (409 Conflict) y la transacción revierte todo.
     *
     * @return true si el estudiante existía y se eliminó
     */
    @Transactional
    public boolean eliminar(int id) {
        Optional<Integer> idUsuarioOpt = obtenerIdUsuario(id);
        if (idUsuarioOpt.isEmpty()) {
            return false;
        }
        jdbc.update("DELETE FROM estudiante WHERE id_estudiante = ?", id);
        jdbc.update("DELETE FROM usuario WHERE id_usuario = ?", idUsuarioOpt.get());
        return true;
    }

    /** Obtiene el id_usuario asociado a un id_estudiante. */
    private Optional<Integer> obtenerIdUsuario(int idEstudiante) {
        return jdbc.query(
                "SELECT id_usuario FROM estudiante WHERE id_estudiante = ?",
                (rs, fila) -> rs.getInt("id_usuario"),
                idEstudiante).stream().findFirst();
    }
}