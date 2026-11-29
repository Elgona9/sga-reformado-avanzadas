/**
 * Lógica base de la interfaz del SGA Reformado (R9).
 * - Maneja la navegación por pestañas y el toggle del decorado navideño.
 * - Consume GET /api/grupos y GET /api/asignaturas mediante fetch.
 * - Expone utilidades compartidas en window.SGA (apiFetch, mostrarError, mostrarExito)
 *   para que los módulos de inscripciones (A) y calificaciones (B) muestren errores de la API.
 */

let gruposCargados = [];
let periodosCargados = false;

/** Muestra un mensaje en la barra global de alertas. */
function mostrarAlerta(tipo, mensaje) {
    const alerta = document.getElementById("alerta-global");
    alerta.textContent = mensaje;
    alerta.className = `alerta alerta--${tipo}`;
}

/** Oculta la barra global de alertas. */
function limpiarAlerta() {
    const alerta = document.getElementById("alerta-global");
    alerta.textContent = "";
    alerta.className = "alerta alerta--oculta";
}

/**
 * Envuelve fetch para consumir la API REST del SGA.
 * Si la API responde con error (400, 404, 409, 500), extrae el campo {"error": "..."}
 * y lanza una excepción con el mensaje exacto devuelto por el servidor.
 */
async function apiFetch(url, opciones = {}) {
    const respuesta = await fetch(url, opciones);
    const texto = await respuesta.text();
    let datos = null;

    if (texto) {
        try {
            datos = JSON.parse(texto);
        } catch {
            datos = { error: texto };
        }
    }

    if (!respuesta.ok) {
        const mensaje = (datos && datos.error)
            ? datos.error
            : `Error HTTP ${respuesta.status}`;
        throw new Error(mensaje);
    }

    return datos;
}

/** Configura el cambio entre pestañas (Grupos, Inscripciones, Calificaciones). */
function inicializarPestanas() {
    const botones = document.querySelectorAll(".tab");
    botones.forEach((boton) => {
        boton.addEventListener("click", () => {
            limpiarAlerta();
            botones.forEach((b) => b.classList.remove("tab--activa"));
            document.querySelectorAll(".vista").forEach((v) => v.classList.remove("vista--activa"));

            boton.classList.add("tab--activa");
            const vista = document.getElementById(boton.dataset.vista);
            if (vista) {
                vista.classList.add("vista--activa");
            }
        });
    });
}

/** Activa o desactiva la clase .tema-navidad en el <body>. */
function inicializarToggleNavidad() {
    const boton = document.getElementById("btn-toggle-navidad");
    boton.addEventListener("click", () => {
        const activo = document.body.classList.toggle("tema-navidad");
        boton.textContent = activo ? "Decorado navideño: ON" : "Decorado navideño: OFF";
    });
}

/** Llena el filtro de asignaturas usando GET /api/asignaturas. */
async function cargarFiltroAsignaturas() {
    const select = document.getElementById("filtro-asignatura");
    try {
        const asignaturas = await apiFetch("/api/asignaturas");
        asignaturas.forEach((a) => {
            const opcion = document.createElement("option");
            opcion.value = a.id;
            opcion.textContent = `${a.codigo} · ${a.nombre}`;
            select.appendChild(opcion);
        });
    } catch (error) {
        mostrarAlerta("error", `No se pudieron cargar las asignaturas: ${error.message}`);
    }
}

/** Llena el filtro de periodos a partir de los grupos consultados inicialmente. */
function poblarFiltroPeriodos(grupos) {
    if (periodosCargados) {
        return;
    }
    const select = document.getElementById("filtro-periodo");
    const mapa = new Map();
    grupos.forEach((g) => {
        if (!mapa.has(g.idPeriodo)) {
            mapa.set(g.idPeriodo, g.periodoCodigo);
        }
    });

    Array.from(mapa.entries())
        .sort((a, b) => b[1].localeCompare(a[1]))
        .forEach(([idPeriodo, codigo]) => {
            const opcion = document.createElement("option");
            opcion.value = idPeriodo;
            opcion.textContent = codigo;
            select.appendChild(opcion);
        });

    periodosCargados = true;
}

/** Consulta GET /api/grupos aplicando los filtros seleccionados. */
async function cargarGrupos() {
    limpiarAlerta();
    const idPeriodo = document.getElementById("filtro-periodo").value;
    const idAsignatura = document.getElementById("filtro-asignatura").value;
    const tbody = document.getElementById("tabla-grupos-body");
    tbody.innerHTML = '<tr><td colspan="9" class="tabla__vacia">Cargando grupos...</td></tr>';

    const params = new URLSearchParams();
    if (idPeriodo) params.append("idPeriodo", idPeriodo);
    if (idAsignatura) params.append("idAsignatura", idAsignatura);

    const query = params.toString() ? `?${params.toString()}` : "";

    try {
        gruposCargados = await apiFetch(`/api/grupos${query}`);
        poblarFiltroPeriodos(gruposCargados);
        renderizarTablaGrupos();
    } catch (error) {
        tbody.innerHTML = '<tr><td colspan="9" class="tabla__vacia">No fue posible cargar los grupos.</td></tr>';
        mostrarAlerta("error", error.message);
    }
}

/** Dibuja las filas de la tabla aplicando también la búsqueda rápida en memoria. */
function renderizarTablaGrupos() {
    const tbody = document.getElementById("tabla-grupos-body");
    const contador = document.getElementById("contador-grupos");
    const texto = document.getElementById("filtro-busqueda").value.trim().toLowerCase();

    const filtrados = gruposCargados.filter((g) => {
        if (!texto) return true;
        const cadena = `${g.asignaturaCodigo} ${g.asignaturaNombre} ${g.docente} ${g.espacioCodigo} ${g.periodoCodigo} ${g.estado}`.toLowerCase();
        return cadena.includes(texto);
    });

    contador.textContent = `Mostrando ${filtrados.length} de ${gruposCargados.length} grupos`;

    if (filtrados.length === 0) {
        tbody.innerHTML = '<tr><td colspan="9" class="tabla__vacia">No hay grupos que coincidan con el filtro.</td></tr>';
        return;
    }

    tbody.innerHTML = filtrados.map((g) => {
        const claseEstado = `etiqueta--${String(g.estado || "").toLowerCase()}`;
        return `
            <tr>
                <td>${g.idGrupo}</td>
                <td>${escaparHtml(g.periodoCodigo)}</td>
                <td><strong>${escaparHtml(g.asignaturaCodigo)}</strong> · ${escaparHtml(g.asignaturaNombre)}</td>
                <td>${g.numero}</td>
                <td>${escaparHtml(g.docente)}</td>
                <td>${escaparHtml(g.espacioCodigo)}</td>
                <td><span class="etiqueta ${claseEstado}">${escaparHtml(g.estado)}</span></td>
                <td>${g.inscritos} / ${g.cupoMaximo} (${g.porcentajeOcupacion}%)</td>
                <td>${g.cuposDisponibles}</td>
            </tr>
        `;
    }).join("");
}

/** Escapa caracteres especiales HTML antes de insertarlos en la tabla. */
function escaparHtml(valor) {
    return String(valor ?? "")
        .replaceAll("&", "&amp;")
        .replaceAll("<", "&lt;")
        .replaceAll(">", "&gt;")
        .replaceAll('"', "&quot;");
}

/** Expone utilidades globales para los módulos de inscripciones (A) y calificaciones (B). */
window.SGA = {
    apiFetch,
    mostrarError: (msg) => mostrarAlerta("error", msg),
    mostrarExito: (msg) => mostrarAlerta("exito", msg),
    limpiarAlerta,
    recargarGrupos: cargarGrupos
};

document.addEventListener("DOMContentLoaded", () => {
    inicializarPestanas();
    inicializarToggleNavidad();

    document.getElementById("form-filtros-grupos").addEventListener("submit", (e) => {
        e.preventDefault();
        cargarGrupos();
    });

    document.getElementById("filtro-busqueda").addEventListener("input", renderizarTablaGrupos);
    document.getElementById("btn-recargar-grupos").addEventListener("click", cargarGrupos);

    document.getElementById("btn-limpiar-filtros").addEventListener("click", () => {
        document.getElementById("filtro-periodo").value = "";
        document.getElementById("filtro-asignatura").value = "";
        document.getElementById("filtro-busqueda").value = "";
        cargarGrupos();
    });

    cargarFiltroAsignaturas();
    cargarGrupos();
});