package co.edu.udistrital.sga.controller;

import java.net.URI;
import java.util.List;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import co.edu.udistrital.sga.exception.RecursoNoEncontradoException;
import co.edu.udistrital.sga.exception.SolicitudInvalidaException;
import co.edu.udistrital.sga.model.Estudiante;
import co.edu.udistrital.sga.model.EstudianteSolicitud;
import co.edu.udistrital.sga.model.HorarioEstudiante;
import co.edu.udistrital.sga.repository.EstudianteRepository;
import co.edu.udistrital.sga.repository.InscripcionRepository;

/**
 * CRUD de estudiantes y consulta de su horario personal.
 *
 * GET    /api/estudiantes                          200  lista
 * GET    /api/estudiantes/{id}                     200  detalle     | 404 si no existe
 * GET    /api/estudiantes/{idEstudiante}/horario   200  horario (filtro opcional periodo) | 404 si el estudiante no existe
 * POST   /api/estudiantes                          201  creado      | 400 datos inválidos | 409 UNIQUE/FK/CHECK violado
 * PUT    /api/estudiantes/{id}                     200  actualizado | 404 | 400 | 409
 * DELETE /api/estudiantes/{id}                     204  eliminado   | 404 | 409 si tiene inscripciones o bitácora asociada
 */
@RestController
@RequestMapping("/api/estudiantes")
public class EstudianteController {

    private final EstudianteRepository repositorio;
    // El horario personal sale de las inscripciones, por eso lo sirve InscripcionRepository.
    private final InscripcionRepository inscripciones;

    public EstudianteController(EstudianteRepository repositorio, InscripcionRepository inscripciones) {
        this.repositorio = repositorio;
        this.inscripciones = inscripciones;
    }

    @GetMapping
    public List<Estudiante> listar() {
        return repositorio.listar();
    }

    @GetMapping("/{id}")
    public Estudiante obtener(@PathVariable int id) {
        return repositorio.buscarPorId(id).orElseThrow(() -> noExiste(id));
    }

    /**
     * Horario personal del estudiante: los bloques de los grupos donde está
     * 'Inscrito', ordenados por día y hora. El parámetro periodo (por ejemplo
     * 2026-3) es opcional. Se comprueba antes que el estudiante exista para
     * distinguir un 404 de un horario vacío (200 con lista vacía).
     */
    @GetMapping("/{idEstudiante}/horario")
    public List<HorarioEstudiante> horario(
            @PathVariable int idEstudiante,
            @RequestParam(required = false) String periodo) {
        if (repositorio.buscarPorId(idEstudiante).isEmpty()) {
            throw noExiste(idEstudiante);
        }
        return inscripciones.listarHorarioEstudiante(idEstudiante, periodo);
    }

    @PostMapping
    public ResponseEntity<Estudiante> crear(@RequestBody EstudianteSolicitud cuerpo) {
        validar(cuerpo, true);
        int id = repositorio.crear(cuerpo);
        Estudiante creado = repositorio.buscarPorId(id).orElseThrow(() -> noExiste(id));
        return ResponseEntity.created(URI.create("/api/estudiantes/" + id)).body(creado);
    }

    @PutMapping("/{id}")
    public Estudiante actualizar(@PathVariable int id, @RequestBody EstudianteSolicitud cuerpo) {
        validar(cuerpo, false);
        if (!repositorio.actualizar(id, cuerpo)) {
            throw noExiste(id);
        }
        return repositorio.buscarPorId(id).orElseThrow(() -> noExiste(id));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> eliminar(@PathVariable int id) {
        if (!repositorio.eliminar(id)) {
            throw noExiste(id);
        }
        return ResponseEntity.noContent().build();
    }

    private RecursoNoEncontradoException noExiste(int id) {
        return new RecursoNoEncontradoException("El estudiante " + id + " no existe");
    }

    /**
     * Validaciones básicas de forma; las reglas de fondo (UNIQUE en documento/correo/código,
     * dominio @udistrital.edu.co, formato de 11 dígitos, FK de programa y trigger de rol)
     * las aplica PostgreSQL.
     */
    private void validar(EstudianteSolicitud s, boolean esCreacion) {
        if (s == null) {
            throw new SolicitudInvalidaException("Debe enviar los datos del estudiante");
        }
        if (esCreacion && (s.documento() == null || s.documento().isBlank())) {
            throw new SolicitudInvalidaException("El documento es obligatorio");
        }
        if (s.nombres() == null || s.nombres().isBlank()) {
            throw new SolicitudInvalidaException("Los nombres son obligatorios");
        }
        if (s.apellidos() == null || s.apellidos().isBlank()) {
            throw new SolicitudInvalidaException("Los apellidos son obligatorios");
        }
        if (s.correoInstitucional() == null || s.correoInstitucional().isBlank()) {
            throw new SolicitudInvalidaException("El correo institucional es obligatorio");
        }
        if (s.nombreUsuario() == null || s.nombreUsuario().isBlank()) {
            throw new SolicitudInvalidaException("El nombre de usuario es obligatorio");
        }
        if (esCreacion && (s.contrasena() == null || s.contrasena().isBlank())) {
            throw new SolicitudInvalidaException("La contraseña es obligatoria");
        }
        if (s.codigo() == null || s.codigo().isBlank()) {
            throw new SolicitudInvalidaException("El código estudiantil es obligatorio");
        }
        if (s.idPrograma() == null) {
            throw new SolicitudInvalidaException("El programa (idPrograma) es obligatorio");
        }
        if (s.semestreActual() == null || s.semestreActual() <= 0) {
            throw new SolicitudInvalidaException("El semestre actual debe ser un número mayor que cero");
        }
    }
}