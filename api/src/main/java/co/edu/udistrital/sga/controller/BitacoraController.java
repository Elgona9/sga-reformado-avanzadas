package co.edu.udistrital.sga.controller;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.List;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import co.edu.udistrital.sga.exception.SolicitudInvalidaException;
import co.edu.udistrital.sga.model.RegistroBitacora;
import co.edu.udistrital.sga.repository.BitacoraRepository;

/**
 * Consulta de la bitácora de auditoría con filtros opcionales.
 *
 * GET /api/bitacora?usuario=&accion=&desde=&hasta=  200 lista | 400 fechas inválidas
 */
@RestController
@RequestMapping("/api/bitacora")
public class BitacoraController {

    private final BitacoraRepository repositorio;

    public BitacoraController(BitacoraRepository repositorio) {
        this.repositorio = repositorio;
    }

    @GetMapping
    public List<RegistroBitacora> consultar(
            @RequestParam(required = false) Integer usuario,
            @RequestParam(required = false) String accion,
            @RequestParam(required = false) String desde,
            @RequestParam(required = false) String hasta) {

        LocalDate fechaDesde = parsearFecha(desde, "desde");
        LocalDate fechaHasta = parsearFecha(hasta, "hasta");

        if (fechaDesde != null && fechaHasta != null && fechaDesde.isAfter(fechaHasta)) {
            throw new SolicitudInvalidaException("La fecha 'desde' no puede ser posterior a 'hasta'");
        }

        return repositorio.consultar(usuario, accion, fechaDesde, fechaHasta);
    }

    /** Convierte una fecha en formato YYYY-MM-DD o devuelve 400 si el formato es inválido. */
    private LocalDate parsearFecha(String valor, String nombreParametro) {
        if (valor == null || valor.isBlank()) {
            return null;
        }
        try {
            return LocalDate.parse(valor.trim());
        } catch (DateTimeParseException e) {
            throw new SolicitudInvalidaException(
                    "El parámetro '" + nombreParametro + "' debe tener formato YYYY-MM-DD");
        }
    }
}