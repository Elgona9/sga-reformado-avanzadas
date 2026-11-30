package co.edu.udistrital.sga.controller;

import java.net.URI;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import co.edu.udistrital.sga.exception.SolicitudInvalidaException;
import co.edu.udistrital.sga.model.Inscripcion;
import co.edu.udistrital.sga.model.InscripcionSolicitud;
import co.edu.udistrital.sga.repository.InscripcionRepository;

/**
 * Inscripciones de estudiantes en grupos academicos.
 *
 * POST   /api/inscripciones                201  creada (Location) | 400 datos invalidos o RAISE del procedimiento | 409 restriccion
 *
 * El POST llama al procedimiento pr_inscribir_estudiante (R3): cuenta activa,
 * grupo abierto, ventana de fechas, cupo y traslapes (RN-19 a RN-22) los valida
 * el procedimiento y su mensaje llega tal cual (400).
 */
@RestController
@RequestMapping("/api/inscripciones")
public class InscripcionController {

    private final InscripcionRepository repositorio;

    public InscripcionController(InscripcionRepository repositorio) {
        this.repositorio = repositorio;
    }

    /**
     * Inscribe a un estudiante en un grupo. Valida la forma y delega el resto al
     * procedimiento, cuyos RAISE EXCEPTION llegan como 400. Devuelve 201 con
     * Location y la inscripcion creada.
     */
    @PostMapping
    public ResponseEntity<Inscripcion> crear(@RequestBody InscripcionSolicitud cuerpo) {
        validar(cuerpo);
        Inscripcion creada = repositorio.inscribir(cuerpo.idEstudiante(), cuerpo.idGrupo());
        return ResponseEntity.created(URI.create("/api/inscripciones/" + creada.idInscripcion()))
                .body(creada);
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