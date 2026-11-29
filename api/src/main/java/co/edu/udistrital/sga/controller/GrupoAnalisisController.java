package co.edu.udistrital.sga.controller;

import java.util.List;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import co.edu.udistrital.sga.model.GrupoSobrePromedio;
import co.edu.udistrital.sga.repository.GrupoAnalisisRepository;

/**
 * Endpoints analíticos sobre grupos (R5: subconsulta correlacionada).
 *
 * GET /api/grupos/mas-inscritos-que-el-promedio              200 lista en todos los periodos
 * GET /api/grupos/mas-inscritos-que-el-promedio?idPeriodo=5  200 lista filtrada por periodo
 */
@RestController
@RequestMapping("/api/grupos")
public class GrupoAnalisisController {

    private final GrupoAnalisisRepository repositorio;

    public GrupoAnalisisController(GrupoAnalisisRepository repositorio) {
        this.repositorio = repositorio;
    }

    @GetMapping("/mas-inscritos-que-el-promedio")
    public List<GrupoSobrePromedio> masInscritosQueElPromedio(
            @RequestParam(required = false) Integer idPeriodo) {
        return repositorio.listarConMasInscritosQueElPromedio(idPeriodo);
    }
}