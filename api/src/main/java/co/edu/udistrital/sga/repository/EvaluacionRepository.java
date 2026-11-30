package co.edu.udistrital.sga.repository;

import java.util.ArrayList;
import java.util.List;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import co.edu.udistrital.sga.model.Definitiva;
import co.edu.udistrital.sga.model.EsquemaItem;

/**
 * Consultas de solo lectura del esquema de evaluacion y de la definitiva
 * ponderada (R6: vista con JOINs usada desde un endpoint). El SQL va a mano y la
 * definitiva se toma de la vista vw_definitiva_inscripcion sin recalcular nada.
 */
@Repository
public class EvaluacionRepository {

    private static final RowMapper<EsquemaItem> MAPEADOR_ESQUEMA = (rs, fila) -> new EsquemaItem(
            rs.getInt("id_tipo_evaluacion"),
            rs.getString("tipo_evaluacion"),
            rs.getBigDecimal("porcentaje"));

    private static final RowMapper<Definitiva> MAPEADOR_DEFINITIVA = (rs, fila) -> new Definitiva(
            rs.getInt("id_inscripcion"),
            rs.getInt("id_estudiante"),
            rs.getString("codigo_estudiante"),
            rs.getString("estudiante"),
            rs.getInt("id_grupo"),
            rs.getInt("numero_grupo"),
            rs.getString("periodo"),
            rs.getString("asignatura_codigo"),
            rs.getString("asignatura_nombre"),
            rs.getBigDecimal("porcentaje_evaluado"),
            rs.getBigDecimal("nota_acumulada"),
            rs.getBigDecimal("promedio_ponderado"),
            rs.getBigDecimal("definitiva"));

    private final JdbcTemplate jdbc;

    public EvaluacionRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** @return true si el grupo existe (para distinguir 404 de lista vacia). */
    public boolean existeGrupo(int idGrupo) {
        Integer n = jdbc.queryForObject("SELECT COUNT(*) FROM grupo WHERE id_grupo = ?", Integer.class, idGrupo);
        return n != null && n > 0;
    }

    /** @return true si el estudiante existe (para el 404 del endpoint de estudiante). */
    public boolean existeEstudiante(int idEstudiante) {
        Integer n = jdbc.queryForObject(
                "SELECT COUNT(*) FROM estudiante WHERE id_estudiante = ?", Integer.class, idEstudiante);
        return n != null && n > 0;
    }

    /**
     * Lee el esquema de evaluacion de un grupo: tipo y porcentaje de cada
     * componente, ordenado por porcentaje descendente y nombre. Lista vacia si el
     * grupo existe pero no tiene esquema (el 404 lo decide el controlador).
     */
    public List<EsquemaItem> listarEsquema(int idGrupo) {
        return jdbc.query(
                "SELECT e.id_tipo_evaluacion, t.nombre AS tipo_evaluacion, e.porcentaje "
                        + "FROM esquema_evaluacion e "
                        + "JOIN tipo_evaluacion t ON t.id_tipo_evaluacion = e.id_tipo_evaluacion "
                        + "WHERE e.id_grupo = ? "
                        + "ORDER BY e.porcentaje DESC, t.nombre",
                MAPEADOR_ESQUEMA, idGrupo);
    }

    /**
     * Lista las definitivas desde vw_definitiva_inscripcion, uniendola con
     * estudiante, usuario, grupo, asignatura y periodo. Un solo metodo con filtro
     * dinamico por idGrupo o idEstudiante (WHERE segun el parametro, sin pasar
     * nulos sin tipo a JdbcTemplate), para no duplicar SQL.
     *
     * Semantica de las columnas de la vista:
     *   porcentajeEvaluado : lo ya calificado del esquema (suma de porcentajes con nota)
     *   notaAcumulada      : puntos ya ganados (suma de nota x porcentaje / 100)
     *   promedioPonderado  : nota de lo evaluado hasta hoy; null si aun no hay notas
     *   definitiva         : solo tiene valor cuando se evaluo el 100 % del esquema
     *
     * Orden: por apellidos y nombres del estudiante; para el listado por
     * estudiante ademas por periodo descendente y asignatura.
     */
    public List<Definitiva> listarDefinitivas(Integer idGrupo, Integer idEstudiante) {
        StringBuilder sql = new StringBuilder(
                "SELECT v.id_inscripcion, v.id_estudiante, e.codigo AS codigo_estudiante, "
                + "u.nombres || ' ' || u.apellidos AS estudiante, "
                + "v.id_grupo, g.numero AS numero_grupo, p.codigo AS periodo, "
                + "a.codigo AS asignatura_codigo, a.nombre AS asignatura_nombre, "
                + "v.porcentaje_evaluado, v.nota_acumulada, v.promedio_ponderado, v.definitiva "
                + "FROM vw_definitiva_inscripcion v "
                + "JOIN estudiante e ON e.id_estudiante = v.id_estudiante "
                + "JOIN usuario u ON u.id_usuario = e.id_usuario "
                + "JOIN grupo g ON g.id_grupo = v.id_grupo "
                + "JOIN asignatura a ON a.id_asignatura = g.id_asignatura "
                + "JOIN periodo p ON p.id_periodo = g.id_periodo");

        List<Object> parametros = new ArrayList<>();
        List<String> condiciones = new ArrayList<>();
        if (idGrupo != null) {
            condiciones.add("v.id_grupo = ?");
            parametros.add(idGrupo);
        }
        if (idEstudiante != null) {
            condiciones.add("v.id_estudiante = ?");
            parametros.add(idEstudiante);
        }
        if (!condiciones.isEmpty()) {
            sql.append(" WHERE ").append(String.join(" AND ", condiciones));
        }
        sql.append(" ORDER BY u.apellidos, u.nombres, p.codigo DESC, a.codigo");

        return jdbc.query(sql.toString(), MAPEADOR_DEFINITIVA, parametros.toArray());
    }
}