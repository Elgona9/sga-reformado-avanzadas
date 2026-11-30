package co.edu.udistrital.sga.repository;

import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import co.edu.udistrital.sga.model.HorarioEstudiante;
import co.edu.udistrital.sga.model.Inscripcion;

/** Acceso a la tabla inscripcion y a la vista vw_horario_estudiante con JdbcTemplate (SQL escrito a mano, sin ORM). */
@Repository
public class InscripcionRepository {

    // Consulta base de una inscripcion con sus datos legibles. Cada metodo le
    // agrega su propio WHERE (por id, por estudiante y grupo, o filtros del listado).
    private static final String SELECT_INSCRIPCION =
            "SELECT i.id_inscripcion, i.id_estudiante, e.codigo AS estudiante_codigo, "
            + "u.nombres || ' ' || u.apellidos AS estudiante_nombre, "
            + "i.id_grupo, a.codigo AS asignatura_codigo, a.nombre AS asignatura_nombre, "
            + "g.numero AS grupo_numero, p.codigo AS periodo_codigo, "
            + "i.fecha_inscripcion, i.estado "
            + "FROM inscripcion i "
            + "JOIN estudiante e ON e.id_estudiante = i.id_estudiante "
            + "JOIN usuario u ON u.id_usuario = e.id_usuario "
            + "JOIN grupo g ON g.id_grupo = i.id_grupo "
            + "JOIN asignatura a ON a.id_asignatura = g.id_asignatura "
            + "JOIN periodo p ON p.id_periodo = g.id_periodo";

    private static final RowMapper<Inscripcion> MAPEADOR_INSCRIPCION = (rs, fila) -> new Inscripcion(
            rs.getInt("id_inscripcion"),
            rs.getInt("id_estudiante"),
            rs.getString("estudiante_codigo"),
            rs.getString("estudiante_nombre"),
            rs.getInt("id_grupo"),
            rs.getString("asignatura_codigo"),
            rs.getString("asignatura_nombre"),
            rs.getInt("grupo_numero"),
            rs.getString("periodo_codigo"),
            rs.getObject("fecha_inscripcion", LocalDateTime.class),
            rs.getString("estado"));

    // Fila del horario personal: la vista vw_horario_estudiante ya trae todo resuelto.
    private static final RowMapper<HorarioEstudiante> MAPEADOR_HORARIO_ESTUDIANTE = (rs, fila) -> new HorarioEstudiante(
            rs.getInt("id_estudiante"),
            rs.getString("codigo_estudiante"),
            rs.getString("estudiante"),
            rs.getInt("id_inscripcion"),
            rs.getInt("id_horario"),
            rs.getInt("id_grupo"),
            rs.getString("asignatura_codigo"),
            rs.getString("asignatura_nombre"),
            rs.getInt("numero"),
            rs.getString("periodo_codigo"),
            rs.getString("docente"),
            rs.getString("espacio_codigo"),
            rs.getInt("dia_semana"),
            rs.getString("dia"),
            rs.getObject("hora_inicio", LocalTime.class),
            rs.getObject("hora_fin", LocalTime.class));

    private final JdbcTemplate jdbc;

    public InscripcionRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * Lista las inscripciones, de la más reciente a la más antigua. Los tres
     * filtros son opcionales: el WHERE se arma de forma dinámica según los
     * parámetros recibidos, para no pasar nulos sin tipo a JdbcTemplate (PostgreSQL
     * no deduce el tipo de un parámetro nulo con "? IS NULL OR ...").
     */
    public List<Inscripcion> listar(Integer idEstudiante, Integer idGrupo, String estado) {
        StringBuilder sql = new StringBuilder(SELECT_INSCRIPCION);

        List<Object> parametros = new ArrayList<>();
        List<String> condiciones = new ArrayList<>();
        if (idEstudiante != null) {
            condiciones.add("i.id_estudiante = ?");
            parametros.add(idEstudiante);
        }
        if (idGrupo != null) {
            condiciones.add("i.id_grupo = ?");
            parametros.add(idGrupo);
        }
        if (estado != null) {
            condiciones.add("i.estado = ?");
            parametros.add(estado);
        }
        if (!condiciones.isEmpty()) {
            sql.append(" WHERE ").append(String.join(" AND ", condiciones));
        }
        sql.append(" ORDER BY i.id_inscripcion DESC");

        return jdbc.query(sql.toString(), MAPEADOR_INSCRIPCION, parametros.toArray());
    }

    /** Devuelve la inscripcion con sus datos legibles, o vacío si no existe. */
    public Optional<Inscripcion> buscarPorId(int id) {
        return jdbc.query(SELECT_INSCRIPCION + " WHERE i.id_inscripcion = ?", MAPEADOR_INSCRIPCION, id)
                .stream().findFirst();
    }

    /**
     * Horario personal del estudiante desde vw_horario_estudiante (solo
     * inscripciones en estado 'Inscrito'), ordenado por día y hora de inicio.
     * El periodo es opcional: si es nulo o vacío se devuelven todos los periodos;
     * el WHERE se arma de forma dinámica por la misma razón que en listar. Un
     * estudiante sin inscripciones vigentes (o un periodo sin coincidencias)
     * produce una lista vacía; verificar que el estudiante exista es cosa del
     * controlador.
     */
    public List<HorarioEstudiante> listarHorarioEstudiante(int idEstudiante, String periodo) {
        StringBuilder sql = new StringBuilder(
                "SELECT id_estudiante, codigo_estudiante, estudiante, id_inscripcion, id_horario, "
                + "id_grupo, asignatura_codigo, asignatura_nombre, numero, periodo_codigo, docente, "
                + "espacio_codigo, dia_semana, dia, hora_inicio, hora_fin "
                + "FROM vw_horario_estudiante WHERE id_estudiante = ?");

        List<Object> parametros = new ArrayList<>();
        parametros.add(idEstudiante);
        if (periodo != null && !periodo.isBlank()) {
            sql.append(" AND periodo_codigo = ?");
            parametros.add(periodo.trim());
        }
        sql.append(" ORDER BY dia_semana, hora_inicio");

        return jdbc.query(sql.toString(), MAPEADOR_HORARIO_ESTUDIANTE, parametros.toArray());
    }

    /**
     * Inscribe al estudiante en el grupo mediante pr_inscribir_estudiante, que
     * bloquea grupo y estudiante, valida cuenta activa, grupo abierto, ventana de
     * fechas, cupo y traslapes (RN-19 a RN-22), inserta o reactiva la fila y la
     * audita en bitacora. Sus RAISE EXCEPTION llegan como 400.
     *
     * El procedimiento no tiene parametros OUT, así que el id no vuelve del CALL:
     * se lee después por (id_estudiante, id_grupo), que es UNIQUE. Sirve también
     * cuando la fila existía como 'Retirado' y se reactivó (reinscripción).
     * @Transactional para que el CALL y la lectura compartan transacción y el
     * resultado sea consistente.
     *
     * @return la inscripcion creada (o reactivada) con sus datos legibles.
     */
    @Transactional
    public Inscripcion inscribir(int idEstudiante, int idGrupo) {
        jdbc.update("CALL pr_inscribir_estudiante(?, ?)", idEstudiante, idGrupo);
        return buscarPorEstudianteYGrupo(idEstudiante, idGrupo).orElseThrow(() ->
                new IllegalStateException("La inscripcion no quedo registrada tras pr_inscribir_estudiante"));
    }

    /**
     * Marca la inscripcion como 'Retirado'. El UPDATE lleva "estado <> 'Retirado'"
     * para que la comprobación y el cambio sean una sola operación atómica: dos
     * retiros simultáneos no pueden pasar ambos. La fila se conserva (no se borra)
     * para mantener el historial y las calificaciones; la reinscripción la reactiva
     * pr_inscribir_estudiante. El UPDATE y la relectura comparten transacción.
     *
     * @return la inscripcion actualizada, o vacío si no se tocó ninguna fila (no
     *         existe o ya estaba retirada; el controlador distingue cuál de las dos).
     */
    @Transactional
    public Optional<Inscripcion> retirar(int id) {
        int filas = jdbc.update(
                "UPDATE inscripcion SET estado = 'Retirado' "
                        + "WHERE id_inscripcion = ? AND estado <> 'Retirado'", id);
        if (filas == 0) {
            return Optional.empty();
        }
        return buscarPorId(id);
    }

    /**
     * Elimina la inscripcion. Si tiene calificaciones, la FK de calificacion con
     * ON DELETE RESTRICT lo impide y la base lanza una violación 23503, que el
     * manejador traduce a 409.
     *
     * @return true si la inscripcion existía y se eliminó.
     */
    @Transactional
    public boolean eliminar(int id) {
        return jdbc.update("DELETE FROM inscripcion WHERE id_inscripcion = ?", id) > 0;
    }

    /** Busca la inscripcion de un estudiante en un grupo; vacío si no existe. */
    private Optional<Inscripcion> buscarPorEstudianteYGrupo(int idEstudiante, int idGrupo) {
        return jdbc.query(
                SELECT_INSCRIPCION + " WHERE i.id_estudiante = ? AND i.id_grupo = ?",
                MAPEADOR_INSCRIPCION, idEstudiante, idGrupo)
                .stream().findFirst();
    }
}