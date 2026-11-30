package co.edu.udistrital.sga.repository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import co.edu.udistrital.sga.model.Inscripcion;

/** Acceso a la tabla inscripcion con JdbcTemplate (SQL escrito a mano, sin ORM). */
@Repository
public class InscripcionRepository {

    // Consulta base de una inscripcion con sus datos legibles. Los siguientes
    // commits (GET, retirar) le agregan su WHERE; aqui se filtra por estudiante y grupo.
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

    private final JdbcTemplate jdbc;

    public InscripcionRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * Inscribe al estudiante en el grupo mediante pr_inscribir_estudiante, que
     * bloquea grupo y estudiante, valida cuenta activa, grupo abierto, ventana de
     * fechas, cupo y traslapes (RN-19 a RN-22), inserta o reactiva la fila y la
     * audita en bitacora. Sus RAISE EXCEPTION llegan como 400.
     *
     * El procedimiento no tiene parametros OUT, así que el id no vuelve del CALL:
     * se lee después por (id_estudiante, id_grupo), que es UNIQUE. Sirve también
     * cuando la fila existía como 'Retirado' y se reactivó. @Transactional para que
     * el CALL y la lectura compartan transacción y el resultado sea consistente.
     *
     * @return la inscripcion creada (o reactivada) con sus datos legibles.
     */
    @Transactional
    public Inscripcion inscribir(int idEstudiante, int idGrupo) {
        jdbc.update("CALL pr_inscribir_estudiante(?, ?)", idEstudiante, idGrupo);
        return buscarPorEstudianteYGrupo(idEstudiante, idGrupo).orElseThrow(() ->
                new IllegalStateException("La inscripcion no quedo registrada tras pr_inscribir_estudiante"));
    }

    /** Busca la inscripcion de un estudiante en un grupo; vacío si no existe. */
    private Optional<Inscripcion> buscarPorEstudianteYGrupo(int idEstudiante, int idGrupo) {
        List<Inscripcion> filas = jdbc.query(
                SELECT_INSCRIPCION + " WHERE i.id_estudiante = ? AND i.id_grupo = ?",
                MAPEADOR_INSCRIPCION, idEstudiante, idGrupo);
        return filas.stream().findFirst();
    }
}