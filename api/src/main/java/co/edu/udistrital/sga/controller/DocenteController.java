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
import org.springframework.web.bind.annotation.RestController;

import co.edu.udistrital.sga.exception.RecursoNoEncontradoException;
import co.edu.udistrital.sga.exception.SolicitudInvalidaException;
import co.edu.udistrital.sga.model.Docente;
import co.edu.udistrital.sga.model.DocenteSolicitud;
import co.edu.udistrital.sga.repository.DocenteRepository;

/**
 * CRUD de docentes.
 *
 * GET    /api/docentes        200  lista
 * GET    /api/docentes/{id}   200  detalle     | 404 si no existe
 * POST   /api/docentes        201  creado      | 400 datos inválidos | 409 UNIQUE/FK/CHECK violado
 * PUT    /api/docentes/{id}   200  actualizado | 404 | 400 | 409
 * DELETE /api/docentes/{id}   204  eliminado   | 404 | 409 si tiene grupos o bitácora asociada
 */
@RestController
@RequestMapping("/api/docentes")
public class DocenteController {

    private final DocenteRepository repositorio;

    public DocenteController(DocenteRepository repositorio) {
        this.repositorio = repositorio;
    }

    @GetMapping
    public List<Docente> listar() {
        return repositorio.listar();
    }

    @GetMapping("/{id}")
    public Docente obtener(@PathVariable int id) {
        return repositorio.buscarPorId(id).orElseThrow(() -> noExiste(id));
    }

    @PostMapping
    public ResponseEntity<Docente> crear(@RequestBody DocenteSolicitud cuerpo) {
        validar(cuerpo, true);
        int id = repositorio.crear(cuerpo);
        Docente creado = repositorio.buscarPorId(id).orElseThrow(() -> noExiste(id));
        return ResponseEntity.created(URI.create("/api/docentes/" + id)).body(creado);
    }

    @PutMapping("/{id}")
    public Docente actualizar(@PathVariable int id, @RequestBody DocenteSolicitud cuerpo) {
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
        return new RecursoNoEncontradoException("El docente " + id + " no existe");
    }

    /**
     * Validaciones básicas de forma; las reglas de fondo (UNIQUE en documento/correo,
     * dominio @udistrital.edu.co, FK de departamento y trigger de rol) las aplica PostgreSQL.
     */
    private void validar(DocenteSolicitud s, boolean esCreacion) {
        if (s == null) {
            throw new SolicitudInvalidaException("Debe enviar los datos del docente");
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
        if (s.idDepartamento() == null) {
            throw new SolicitudInvalidaException("El departamento (idDepartamento) es obligatorio");
        }
    }
}