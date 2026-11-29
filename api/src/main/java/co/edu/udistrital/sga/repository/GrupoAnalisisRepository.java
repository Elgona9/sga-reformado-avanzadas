package co.edu.udistrital.sga.repository;

import java.util.ArrayList;
import java.util.List;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import co.edu.udistrital.sga.model.GrupoSobrePromedio;

/**
 * Consultas analíticas sobre grupos con JdbcTemplate (cubre R5: subconsulta correlacionada).
 */
@Repository
public class GrupoAnalisisRepository {

    private static final RowMapper<GrupoSobrePromedio> MAPEADOR = (rs, fila) -> new GrupoSobrePromedio(
            rs.getInt("id_grupo"),
            rs.getString("asignatura_codigo"),
            rs.getString("asignatura_nombre"),
            rs.getInt("numero"),
            rs.getInt("id_periodo"),
            rs.getString("periodo_codigo"),
            rs.getString("docente"),
            rs.getString("estado"),
            rs.getInt("cupo_maximo"),
            rs.getInt("inscritos"),
            rs.getDouble("promedio_periodo"));

    private final JdbcTemplate jdbc;

    public GrupoAnalisisRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * Devuelve los grupos cuya cantidad de inscripciones en estado 'Inscrito'
     * supera el promedio de inscritos de todos los grupos de su mismo periodo.
     *
     * Estructura de la consulta (R5):
     * - Consulta externa: agrupa por grupo (g) y cuenta sus inscripciones con estado = 'Inscrito'.
     * - Subconsulta correlacionada (en SELECT y HAVING): se evalúa para cada periodo externo
     *   (WHERE g2.id_periodo = g.id_periodo) dividiendo el total de inscritos del periodo entre
     *   el número de grupos de ese periodo (incluyendo grupos con 0 inscritos por el LEFT JOIN).
     * - Cláusula HAVING: conserva solo los grupos cuyo conteo supera estrictamente ese promedio.
     *
     * @param idPeriodo filtro opcional por periodo; si es null evalúa todos los periodos
     */
    public List<GrupoSobrePromedio> listarConMasInscritosQueElPromedio(Integer idPeriodo) {
        StringBuilder sql = new StringBuilder(
                "/* Consulta externa: reúne cada grupo con su asignatura, periodo, docente y total de inscritos */ "
                + "SELECT g.id_grupo, "
                + "a.codigo AS asignatura_codigo, "
                + "a.nombre AS asignatura_nombre, "
                + "g.numero, "
                + "g.id_periodo, "
                + "p.codigo AS periodo_codigo, "
                + "u.nombres || ' ' || u.apellidos AS docente, "
                + "g.estado, "
                + "g.cupo_maximo, "
                + "COUNT(i.id_inscripcion) FILTER (WHERE i.estado = 'Inscrito') AS inscritos, "
                + "/* Subconsulta correlacionada: promedio de inscritos por grupo en el mismo periodo (g.id_periodo) */ "
                + "ROUND(( "
                + "    SELECT COUNT(i2.id_inscripcion) FILTER (WHERE i2.estado = 'Inscrito')::numeric "
                + "           / NULLIF(COUNT(DISTINCT g2.id_grupo), 0) "
                + "    FROM grupo g2 "
                + "    LEFT JOIN inscripcion i2 ON i2.id_grupo = g2.id_grupo "
                + "    WHERE g2.id_periodo = g.id_periodo "
                + "), 2) AS promedio_periodo "
                + "FROM grupo g "
                + "JOIN asignatura a ON a.id_asignatura = g.id_asignatura "
                + "JOIN periodo p ON p.id_periodo = g.id_periodo "
                + "JOIN docente d ON d.id_docente = g.id_docente "
                + "JOIN usuario u ON u.id_usuario = d.id_usuario "
                + "LEFT JOIN inscripcion i ON i.id_grupo = g.id_grupo ");

        List<Object> parametros = new ArrayList<>();
        if (idPeriodo != null) {
            sql.append("WHERE g.id_periodo = ? ");
            parametros.add(idPeriodo);
        }

        sql.append(
                "GROUP BY g.id_grupo, a.codigo, a.nombre, g.numero, g.id_periodo, p.codigo, "
                + "u.nombres, u.apellidos, g.estado, g.cupo_maximo "
                + "/* Filtra solo los grupos cuyos inscritos superan el promedio de su propio periodo */ "
                + "HAVING COUNT(i.id_inscripcion) FILTER (WHERE i.estado = 'Inscrito') > ( "
                + "    SELECT COUNT(i2.id_inscripcion) FILTER (WHERE i2.estado = 'Inscrito')::numeric "
                + "           / NULLIF(COUNT(DISTINCT g2.id_grupo), 0) "
                + "    FROM grupo g2 "
                + "    LEFT JOIN inscripcion i2 ON i2.id_grupo = g2.id_grupo "
                + "    WHERE g2.id_periodo = g.id_periodo "
                + ") "
                + "ORDER BY p.codigo DESC, inscritos DESC, g.id_grupo");

        return jdbc.query(sql.toString(), MAPEADOR, parametros.toArray());
    }
}