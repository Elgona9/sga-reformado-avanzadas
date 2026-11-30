package co.edu.udistrital.sga.controller;

import java.net.URI;
import java.util.List;
import java.util.Set;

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
import co.edu.udistrital.sga.model.Inscripcion;
import co.edu.udistrital.sga.model.InscripcionSolicitud;
import co.edu.udistrital.sga.repository.InscripcionRepository;

/**
 * Inscripciones de estudiantes en grupos academicos.
 *
 * GET    /api/inscripciones                200  lista (filtros opcionales idEstudiante, idGrupo, estado) | 400 estado invalido
 * GET    /api/inscripciones/{id}           200  detalle | 404 si no existe
 * POST   /api/inscripciones                201  creada (Location) | 400 datos invalidos o RAISE del procedimiento | 409 restriccion
 * PUT    /api/inscripciones/{id}/retirar   200  retirada | 404 | 400 si ya estaba Retirado
 * DELETE /api/inscripciones/{id}           204  eliminada | 404 | 409 si tiene calificaciones
 *
 * El POST llama al procedimiento pr_inscribir_estudiante (R3): cuenta activa,
 * grupo abierto, ventana de fechas, cupo y traslapes (RN-19 a RN-22) los valida
 * el procedimiento y su mensaje llega tal cual (400). La reinscripcion no tiene
 * endpoint propio: repetir el POST con el mismo estudiante y grupo reactiva la
 * fila 'Retirado' (mismo idInscripcion) y responde 201.
 */
@RestController
@RequestMapping("/api/inscripciones")
public class InscripcionController {

    // Valores permitidos por el CHECK de inscripcion.estado.
    private static final Set<String> ESTADOS = Set.of("Inscrito", "Retirado", "EnEspera");

    private final InscripcionRepository repositorio;

    public InscripcionController(InscripcionRepository repositorio) {
        this.repositorio = repositorio;
    }

    /** Lista las inscripciones; idEstudiante, idGrupo y estado filtran de forma opcional. */
    @GetMapping
    public List<Inscripcion> listar(
            @RequestParam(required = false) Integer idEstudiante,
            @RequestParam(required = false) Integer idGrupo,
            @RequestParam(required = false) String estado) {
        if (estado != null && !ESTADOS.contains(estado)) {
            throw new SolicitudInvalidaException(
                    "El estado debe ser Inscrito, Retirado o EnEspera");
        }
        return repositorio.listar(idEstudiante, idGrupo, estado);
    }

    /** Detalle de una inscripcion; 404 si no existe. */
    @GetMapping("/{id}")
    public Inscripcion obtener(@PathVariable int id) {
        return repositorio.buscarPorId(id).orElseThrow(() -> noExiste(id));
    }

    /**
     * Inscribe a un estudiante en un grupo. Valida la forma y delega el resto al
     * procedimiento, cuyos RAISE EXCEPTION llegan como 400. Devuelve 201 con
     * Location y la inscripcion creada (o reactivada si estaba Retirado).
     */
    @PostMapping
    public ResponseEntity<Inscripcion> crear(@RequestBody InscripcionSolicitud cuerpo) {
        validar(cuerpo);
        Inscripcion creada = repositorio.inscribir(cuerpo.idEstudiante(), cuerpo.idGrupo());
        return ResponseEntity.created(URI.create("/api/inscripciones/" + creada.idInscripcion()))
                .body(creada);
    }

    /**
     * Retira al estudiante del grupo (estado 'Retirado'); la fila se conserva.
     * 404 si la inscripcion no existe, 400 si ya estaba retirada.
     */
    @PutMapping("/{id}/retirar")
    public Inscripcion retirar(@PathVariable int id) {
        return repositorio.retirar(id).orElseThrow(() -> errorDeRetiro(id));
    }

    /** Elimina una inscripcion; 404 si no existe, 409 si tiene calificaciones (FK RESTRICT). */
    @DeleteMapping("/{id}")
    public ResponseEntity<Void> eliminar(@PathVariable int id) {
        if (!repositorio.eliminar(id)) {
            throw noExiste(id);
        }
        return ResponseEntity.noContent().build();
    }

    private RecursoNoEncontradoException noExiste(int id) {
        return new RecursoNoEncontradoException("La inscripcion " + id + " no existe");
    }

    /**
     * El retiro no actualizo ninguna fila: o la inscripcion no existe (404) o ya
     * estaba en estado Retirado (400). Se consulta solo para decidir cual de las dos.
     */
    private RuntimeException errorDeRetiro(int id) {
        if (repositorio.buscarPorId(id).isEmpty()) {
            return noExiste(id);
        }
        return new SolicitudInvalidaException(
                "La inscripcion " + id + " ya se encuentra en estado Retirado");
    }

    /**
     * Validaciones de forma del POST. Las reglas de fondo (estado de la cuenta,
     * estado del grupo, ventana de fechas, cupo y traslapes RN-19 a RN-22) las
     * aplica pr_inscribir_estudiante; aqui no se duplican.
     */
    private void validar(InscripcionSolicitud s) {
        if (s == null) {
            throw new SolicitudInvalidaException("Debe enviar los datos de la inscripcion");
        }
        if (s.idEstudiante() == null) {
            throw new SolicitudInvalidaException("El estudiante (idEstudiante) es obligatorio");
        }
        if (s.idGrupo() == null) {
            throw new SolicitudInvalidaException("El grupo (idGrupo) es obligatorio");
        }
    }
}