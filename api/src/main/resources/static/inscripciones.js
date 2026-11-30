/**
 * Pantalla de inscripciones del SGA Reformado (Frente A, R8/R9).
 * - Llena los selectores con GET /api/estudiantes y GET /api/grupos; el periodo
 *   académico (por defecto el más reciente) filtra grupos, inscripciones y horario.
 * - Inscribe con POST /api/inscripciones; retira con PUT /api/inscripciones/{id}/retirar
 *   y reinscribe repitiendo el POST (pr_inscribir_estudiante reactiva la fila 'Retirado').
 * - Muestra las inscripciones del estudiante y su horario en una cuadrícula semanal.
 * - Los errores 400/409 de la API (cupo lleno, traslape, grupo cerrado, fuera de ventana)
 *   se muestran tal cual en la alerta global con window.SGA.mostrarError.
 * Requiere que app.js se cargue antes: es quien expone window.SGA.
 */
(function () {
    "use strict";

    const SGA = window.SGA;
    const $ = (id) => document.getElementById(id);

    // Cuadrícula: lunes a sábado, franjas de 1 hora de 06:00 a 21:00 (jornada de la Universidad).
    const DIAS = [1, 2, 3, 4, 5, 6];
    const HORA_INICIO = 6;
    const HORA_FIN = 21;

    let grupos = [];            // todos los grupos de GET /api/grupos, ya ordenados
    let periodoListo = false;   // el selector de periodo se arma una sola vez
    let periodoVigente = "";    // el periodo más reciente (2026-3 con los datos actuales)
    // Se incrementa en cada carga del estudiante: descarta respuestas viejas si el usuario cambia rápido.
    let version = 0;

    function escapar(valor) {
        return String(valor ?? "")
            .replaceAll("&", "&amp;").replaceAll("<", "&lt;")
            .replaceAll(">", "&gt;").replaceAll('"', "&quot;");
    }

    const vacia = (columnas, texto) =>
        `<tr><td colspan="${columnas}" class="tabla__vacia">${texto}</td></tr>`;

    // "2026-11-30T01:21:33.12" -> "2026-11-30 01:21".
    const formatearFecha = (v) => String(v ?? "").replace("T", " ").slice(0, 16);
    // "07:30:00" -> minutos desde medianoche (450).
    const aMinutos = (v) => { const [h, m] = String(v).split(":"); return Number(h) * 60 + Number(m); };
    const dosDigitos = (n) => String(n).padStart(2, "0");

    /** Reemplaza las opciones de un select conservando la selección si sigue existiendo. */
    function llenarSelect(select, placeholder, items) {
        const previo = select.value;
        select.innerHTML = "";
        select.add(new Option(placeholder, ""));
        items.forEach(([valor, texto]) => select.add(new Option(texto, valor)));
        select.value = previo;
        if (select.selectedIndex < 0) select.value = "";
    }

    async function cargarSelectorEstudiantes() {
        try {
            const lista = await SGA.apiFetch("/api/estudiantes");
            llenarSelect($("insc-estudiante"), "Seleccione un estudiante", lista.map((e) => [
                e.id,
                `${e.codigo} · ${e.nombres} ${e.apellidos}${e.estado && e.estado !== "Activo" ? " · " + e.estado : ""}`
            ]));
        } catch (error) {
            SGA.mostrarError(`No se pudieron cargar los estudiantes: ${error.message}`);
        }
    }

    /** Periodos únicos de los grupos, el más reciente primero y seleccionado; "Todos" al final. */
    function iniciarSelectorPeriodo() {
        const periodos = [...new Set(grupos.map((g) => g.periodoCodigo))].sort().reverse();
        periodoVigente = periodos[0] || "";
        const select = $("insc-periodo");
        select.innerHTML = "";
        periodos.forEach((p) => select.add(new Option(p, p)));
        select.add(new Option("Todos los periodos", ""));
        select.value = periodoVigente;
        periodoListo = true;
    }

    /** Carga los grupos y repinta el selector; el periodo elegido filtra sus opciones. */
    async function cargarGrupos() {
        try {
            grupos = await SGA.apiFetch("/api/grupos");
            grupos.sort((a, b) => b.periodoCodigo.localeCompare(a.periodoCodigo)
                || a.asignaturaCodigo.localeCompare(b.asignaturaCodigo) || a.numero - b.numero);
            if (!periodoListo) iniciarSelectorPeriodo();
            pintarSelectorGrupos();
        } catch (error) {
            SGA.mostrarError(`No se pudieron cargar los grupos: ${error.message}`);
        }
    }

    /** Opciones: periodo, asignatura, grupo, cupos y estado, solo del periodo seleccionado. */
    function pintarSelectorGrupos() {
        const periodo = $("insc-periodo").value;
        const lista = periodo ? grupos.filter((g) => g.periodoCodigo === periodo) : grupos;
        llenarSelect($("insc-grupo"), "Seleccione un grupo", lista.map((g) => [
            g.idGrupo,
            `${g.periodoCodigo} · ${g.asignaturaCodigo} ${g.asignaturaNombre} · Grupo ${g.numero} · ${g.cuposDisponibles} cupos · ${g.estado}`
        ]));
    }

    function accionesDe(i) {
        if (i.estado === "Inscrito") {
            return `<button type="button" class="btn btn--borde btn--chico" data-accion="retirar" data-id="${i.idInscripcion}">Retirar</button>`;
        }
        if (i.estado === "Retirado") {
            return `<button type="button" class="btn btn--primario btn--chico" data-accion="reinscribir" data-estudiante="${i.idEstudiante}" data-grupo="${i.idGrupo}">Reinscribir</button>`;
        }
        return "—"; // EnEspera: no hay acción disponible
    }

    /** La API no filtra inscripciones por periodo: se filtra aquí cuando no es "Todos". */
    function pintarInscripciones(todas) {
        const periodo = $("insc-periodo").value;
        const lista = periodo ? todas.filter((i) => i.periodoCodigo === periodo) : todas;
        const nombre = $("insc-estudiante").selectedOptions[0].textContent;
        $("insc-contador").textContent =
            `${lista.length} inscripciones de ${nombre}${periodo ? " en el periodo " + periodo : ""}`;
        $("insc-tabla-body").innerHTML = lista.length === 0
            ? vacia(7, "Este estudiante no tiene inscripciones en este periodo.")
            : lista.map((i) => `
                <tr>
                    <td>${i.idInscripcion}</td>
                    <td>${escapar(i.periodoCodigo)}</td>
                    <td><strong>${escapar(i.asignaturaCodigo)}</strong> · ${escapar(i.asignaturaNombre)}</td>
                    <td>${i.grupoNumero}</td>
                    <td>${escapar(formatearFecha(i.fechaInscripcion))}</td>
                    <td><span class="etiqueta etiqueta--${escapar(String(i.estado).toLowerCase())}">${escapar(i.estado)}</span></td>
                    <td>${accionesDe(i)}</td>
                </tr>`).join("");
    }

    /** Tarjeta compacta de un bloque: código · grupo y salón; el title lleva materia y docente. */
    function bloqueHtml(b) {
        const detalle = `${b.asignaturaNombre} · ${b.docente} (${b.periodoCodigo})`;
        return `<div class="horario-bloque horario-bloque--${b.idGrupo % 3}" title="${escapar(detalle)}">
                    <strong>${escapar(b.asignaturaCodigo)} · Gr. ${b.numero}</strong>
                    <span>${escapar(b.espacioCodigo)}</span>
                </div>`;
    }

    /**
     * Dibuja la cuadrícula: una fila por franja de 1 hora y una columna por día.
     * Un bloque aparece en toda franja con la que se solapa (inicio < fin de la franja
     * y fin > inicio de la franja), así también salen los que empiezan a y media.
     */
    function pintarHorario(lista, periodo) {
        const filas = [];
        for (let h = HORA_INICIO; h < HORA_FIN; h++) {
            const ini = h * 60;
            const celdas = DIAS.map((dia) => {
                const bloques = lista.filter((b) => b.diaSemana === dia
                    && aMinutos(b.horaInicio) < ini + 60 && aMinutos(b.horaFin) > ini);
                return `<td>${bloques.map(bloqueHtml).join("")}</td>`;
            }).join("");
            filas.push(`<tr><th scope="row" class="horario-hora">${dosDigitos(h)}:00 - ${dosDigitos(h + 1)}:00</th>${celdas}</tr>`);
        }
        $("horario-body").innerHTML = filas.join("");

        const fuera = lista.filter((b) => b.diaSemana > 6
            || aMinutos(b.horaFin) <= HORA_INICIO * 60 || aMinutos(b.horaInicio) >= HORA_FIN * 60).length;
        $("horario-resumen").textContent = periodo === null
            ? "Seleccione un estudiante."
            : `Periodo ${periodo || "—"} · ${lista.length} bloques`
                + (fuera ? ` · ${fuera} fuera de la cuadrícula (domingo o fuera de 06:00-21:00)` : "");
    }

    /**
     * Consulta en paralelo las inscripciones y el horario del estudiante seleccionado.
     * El horario va siempre de un solo periodo (el elegido o, con "Todos", el vigente)
     * para que la cuadrícula no mezcle semestres distintos.
     */
    async function cargarDatosEstudiante() {
        const id = $("insc-estudiante").value;
        const miVersion = ++version;
        if (!id) {
            $("insc-contador").textContent = "Seleccione un estudiante.";
            $("insc-tabla-body").innerHTML = vacia(7, "Seleccione un estudiante para ver sus inscripciones.");
            pintarHorario([], null);
            return;
        }
        const periodoHorario = $("insc-periodo").value || periodoVigente;
        const query = periodoHorario ? `?periodo=${encodeURIComponent(periodoHorario)}` : "";
        try {
            const [inscripciones, horario] = await Promise.all([
                SGA.apiFetch(`/api/inscripciones?idEstudiante=${id}`),
                SGA.apiFetch(`/api/estudiantes/${id}/horario${query}`)
            ]);
            if (miVersion !== version) return;
            pintarInscripciones(inscripciones);
            pintarHorario(horario, periodoHorario);
        } catch (error) {
            if (miVersion !== version) return;
            $("insc-tabla-body").innerHTML = vacia(7, "No fue posible cargar las inscripciones.");
            pintarHorario([], null);
            $("horario-resumen").textContent = "No fue posible cargar el horario.";
            SGA.mostrarError(error.message);
        }
    }

    /** POST /api/inscripciones; sirve para inscribir y para reinscribir (misma llamada). */
    function enviarInscripcion(idEstudiante, idGrupo) {
        return SGA.apiFetch("/api/inscripciones", {
            method: "POST",
            headers: { "Content-Type": "application/json" },
            body: JSON.stringify({ idEstudiante: Number(idEstudiante), idGrupo: Number(idGrupo) })
        });
    }

    /**
     * Refresca todo tras un cambio exitoso. recargarGrupos() limpia la alerta al
     * empezar, así que se llama antes de mostrarExito para que el mensaje no se borre.
     */
    async function trasCambio(mensaje) {
        SGA.recargarGrupos();
        SGA.mostrarExito(mensaje);
        await Promise.all([cargarGrupos(), cargarDatosEstudiante()]);
    }

    async function alEnviarFormulario(evento) {
        evento.preventDefault();
        const idEstudiante = $("insc-estudiante").value;
        const idGrupo = $("insc-grupo").value;
        if (!idEstudiante || !idGrupo) {
            SGA.mostrarError("Seleccione un estudiante y un grupo para inscribir.");
            return;
        }
        const boton = evento.target.querySelector('button[type="submit"]');
        boton.disabled = true;
        try {
            const r = await enviarInscripcion(idEstudiante, idGrupo);
            await trasCambio(`Inscripción registrada: ${r.estudianteNombre} en ${r.asignaturaCodigo}, grupo ${r.grupoNumero} (${r.periodoCodigo}).`);
        } catch (error) {
            SGA.mostrarError(error.message); // mensaje exacto del servidor (400 o 409)
        } finally {
            boton.disabled = false;
        }
    }

    /** Delegación de clics sobre los botones Retirar / Reinscribir de la tabla. */
    async function alHacerClicEnAcciones(evento) {
        const boton = evento.target.closest("button[data-accion]");
        if (!boton) return;
        boton.disabled = true;
        try {
            if (boton.dataset.accion === "retirar") {
                await SGA.apiFetch(`/api/inscripciones/${boton.dataset.id}/retirar`, { method: "PUT" });
                await trasCambio(`Inscripción ${boton.dataset.id} retirada: el cupo quedó liberado.`);
            } else {
                const r = await enviarInscripcion(boton.dataset.estudiante, boton.dataset.grupo);
                await trasCambio(`Reinscripción registrada en ${r.asignaturaCodigo}, grupo ${r.grupoNumero} (${r.periodoCodigo}).`);
            }
        } catch (error) {
            SGA.mostrarError(error.message);
            boton.disabled = false;
        }
    }

    document.addEventListener("DOMContentLoaded", () => {
        $("form-inscripcion").addEventListener("submit", alEnviarFormulario);
        $("insc-estudiante").addEventListener("change", () => {
            SGA.limpiarAlerta();
            cargarDatosEstudiante();
        });
        // Cambiar de periodo filtra los grupos del selector y recarga inscripciones y horario.
        $("insc-periodo").addEventListener("change", () => {
            SGA.limpiarAlerta();
            pintarSelectorGrupos();
            cargarDatosEstudiante();
        });
        $("insc-tabla-body").addEventListener("click", alHacerClicEnAcciones);
        // Al abrir la pestaña se refrescan cupos e inscripciones, que pudieron cambiar en otro lado.
        document.querySelector('.tab[data-vista="vista-inscripciones"]').addEventListener("click", () => {
            cargarGrupos();
            cargarDatosEstudiante();
        });

        pintarHorario([], null); // cuadrícula vacía hasta elegir estudiante
        cargarSelectorEstudiantes();
        cargarGrupos();
    });
})();