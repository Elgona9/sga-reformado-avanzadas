/**
 * Módulo de autenticación web conectado a POST /api/auth/login (fn_autenticar_usuario).
 * - Guarda la sesión en sessionStorage y muestra el usuario/rol en el encabezado.
 * - Rellena automáticamente #cal-usuario (auditoría de calificaciones) con idUsuario.
 * - Muestra los errores exactos de PostgreSQL (400) en #alerta-global vía window.SGA.
 */

const CLAVE_SESION = "sga_usuario_autenticado";

/** Lee la sesión guardada en sessionStorage (o null si no hay sesión activa). */
function obtenerSesion() {
    const raw = sessionStorage.getItem(CLAVE_SESION);
    if (!raw) return null;
    try {
        return JSON.parse(raw);
    } catch {
        sessionStorage.removeItem(CLAVE_SESION);
        return null;
    }
}

/** Formatea la fecha ISO de ultimoAcceso a hora legible en Colombia. */
function formatearFechaAcceso(valorIso) {
    if (!valorIso) return "—";
    const fecha = new Date(valorIso);
    if (Number.isNaN(fecha.getTime())) return valorIso;
    return fecha.toLocaleString("es-CO", { dateStyle: "medium", timeStyle: "medium" });
}

/** Actualiza el encabezado, la ficha de sesión y el campo de auditoría (#cal-usuario). */
function actualizarInterfazSesion() {
    const usuario = obtenerSesion();
    const badge = document.getElementById("sesion-info");
    const btnSalir = document.getElementById("btn-cerrar-sesion");
    const resumen = document.getElementById("login-sesion-activa");
    const inputAuditoria = document.getElementById("cal-usuario");

    if (usuario) {
        badge.textContent = `${usuario.nombreCompleto} · ${usuario.rol}`;
        badge.hidden = false;
        btnSalir.hidden = false;

        resumen.hidden = false;
        resumen.innerHTML = `
            <p><strong>Sesión activa:</strong> ${usuario.nombreCompleto} (ID ${usuario.idUsuario})</p>
            <p><strong>Rol:</strong> ${usuario.rol}</p>
            <p><strong>Último acceso registrado en PostgreSQL:</strong> ${formatearFechaAcceso(usuario.ultimoAcceso)}</p>
        `;

        if (inputAuditoria) {
            inputAuditoria.value = String(usuario.idUsuario);
        }
    } else {
        badge.textContent = "";
        badge.hidden = true;
        btnSalir.hidden = true;

        resumen.hidden = true;
        resumen.innerHTML = "";

        if (inputAuditoria) {
            inputAuditoria.value = "";
        }
    }
}

/** Envía las credenciales a POST /api/auth/login. */
async function iniciarSesion(evento) {
    evento.preventDefault();
    window.SGA.limpiarAlerta();

    const nombreUsuario = document.getElementById("login-usuario").value.trim();
    const contrasena = document.getElementById("login-contrasena").value;

    try {
        const usuario = await window.SGA.apiFetch("/api/auth/login", {
            method: "POST",
            headers: { "Content-Type": "application/json" },
            body: JSON.stringify({ nombreUsuario, contrasena })
        });

        sessionStorage.setItem(CLAVE_SESION, JSON.stringify(usuario));
        document.getElementById("login-contrasena").value = "";
        actualizarInterfazSesion();
        window.SGA.mostrarExito(`Bienvenido, ${usuario.nombreCompleto} (${usuario.rol}).`);
    } catch (error) {
        window.SGA.mostrarError(error.message);
    }
}

/** Cierra la sesión actual en el navegador. */
function cerrarSesion() {
    sessionStorage.removeItem(CLAVE_SESION);
    actualizarInterfazSesion();
    window.SGA.mostrarExito("Sesión cerrada.");
}

document.addEventListener("DOMContentLoaded", () => {
    const form = document.getElementById("form-login");
    const btnSalir = document.getElementById("btn-cerrar-sesion");

    if (form) {
        form.addEventListener("submit", iniciarSesion);
    }
    if (btnSalir) {
        btnSalir.addEventListener("click", cerrarSesion);
    }

    actualizarInterfazSesion();
});