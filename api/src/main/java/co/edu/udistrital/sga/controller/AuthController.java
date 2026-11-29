package co.edu.udistrital.sga.controller;

import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import co.edu.udistrital.sga.exception.SolicitudInvalidaException;
import co.edu.udistrital.sga.model.LoginSolicitud;
import co.edu.udistrital.sga.model.UsuarioAutenticado;
import co.edu.udistrital.sga.repository.AuthRepository;

/**
 * Autenticación de usuarios mediante fn_autenticar_usuario (R3).
 *
 * POST /api/auth/login  200 datos del usuario y rol | 400 credenciales inválidas o cuenta no activa
 */
@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final AuthRepository repositorio;

    public AuthController(AuthRepository repositorio) {
        this.repositorio = repositorio;
    }

    @PostMapping("/login")
    public UsuarioAutenticado login(@RequestBody LoginSolicitud cuerpo) {
        if (cuerpo == null) {
            throw new SolicitudInvalidaException("Debe enviar el nombre de usuario y la contraseña");
        }
        if (cuerpo.nombreUsuario() == null || cuerpo.nombreUsuario().isBlank()) {
            throw new SolicitudInvalidaException("El nombre de usuario es obligatorio");
        }
        if (cuerpo.contrasena() == null || cuerpo.contrasena().isBlank()) {
            throw new SolicitudInvalidaException("La contraseña es obligatoria");
        }
        return repositorio.autenticar(cuerpo.nombreUsuario().trim(), cuerpo.contrasena());
    }
}