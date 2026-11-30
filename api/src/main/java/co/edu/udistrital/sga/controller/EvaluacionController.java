package co.edu.udistrital.sga.controller;

import java.util.List;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import co.edu.udistrital.sga.exception.RecursoNoEncontradoException;
import co.edu.udistrital.sga.model.Definitiva;
import co.edu.udistrital.sga.model.EsquemaItem;
import co.edu.udistrital.sga.repository.EvaluacionRepository;

/**
 * Consultas de solo lectura del esquema de evaluacion y de la definitiva
 * ponderada (R6: vista con JOINs usada desde un endpoint).
 *
 * GET /api/grupos/{id}/esquema            200 lista del esquema | 404 si el grupo no existe
 * GET /api/grupos/{id}/definitivas        200 definitivas de los inscritos | 404 si el grupo no existe
 * GET /api/estudiantes/{id}/definitivas   200 definitivas del estudiante | 404 si el estudiante no existe
 *
 * Un grupo que existe pero no tiene esquema o no tiene inscritos devuelve 200
 * con lista vacia (distinto del 404).
 */
@RestController
@RequestMapping("/api")
public class EvaluacionController {

    private final EvaluacionRepository repositorio;

    public EvaluacionController(EvaluacionRepository repositorio) {
        this.repositorio = repositorio;
    }

    /** Esquema de evaluacion de un grupo; 404 si el grupo no existe, lista vacia si no tiene esquema. */
    @GetMapping("/grupos/{id}/esquema")
    public List<EsquemaItem> esquemaDeGrupo(@PathVariable int id) {
        if (!repositorio.existeGrupo(id)) {
            throw grupoNoExiste(id);
        }
        return repositorio.listarEsquema(id);
    }

    /** Definitivas de los inscritos de un grupo; 404 si el grupo no existe, lista vacia si no hay filas. */
    @GetMapping("/grupos/{id}/definitivas")
    public List<Definitiva> definitivasDeGrupo(@PathVariable int id) {
        if (!repositorio.existeGrupo(id)) {
            throw grupoNoExiste(id);
        }
        return repositorio.listarDefinitivas(id, null);
    }

    /** Definitivas de un estudiante en todos sus grupos; 404 si el estudiante no existe. */
    @GetMapping("/estudiantes/{id}/definitivas")
    public List<Definitiva> definitivasDeEstudiante(@PathVariable int id) {
        if (!repositorio.existeEstudiante(id)) {
            throw new RecursoNoEncontradoException("El estudiante " + id + " no existe");
        }
        return repositorio.listarDefinitivas(null, id);
    }

    private RecursoNoEncontradoException grupoNoExiste(int id) {
        return new RecursoNoEncontradoException("El grupo " + id + " no existe");
    }
}