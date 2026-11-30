/**
 * Modulo de calificaciones y definitiva ponderada (Frente B, commit 23, R9).
 * Usa window.SGA.apiFetch para TODO; nunca toca la base directamente.
 * Muestra el mensaje de error exacto que devuelve la API, sin reemplazarlo.
 */
(function () {
    "use strict";

    // Estado en memoria de la pantalla: grupo elegido, su esquema, sus definitivas
    // y la calificacion que se esta editando (null = creando una nueva).
    var grupoActual = null;        // id del grupo elegido
    var esquemaActual = [];        // EsquemaItem[] del grupo
    var definitivasGrupo = [];     // Definitiva[] del grupo (para traducir inscripcion a estudiante)
    var editandoId = null;         // id de la calificacion en edicion

    /** Atajo a window.SGA (apiFetch, mostrarError, mostrarExito, limpiarAlerta, recargarGrupos). */
    function sga() {
        return window.SGA;
    }

    /** Lee el id de usuario para auditoria: usuario autenticado si existe, si no el campo. */
    function idUsuarioAuditoria() {
        if (sga().usuario && sga().usuario.id) {
            return String(sga().usuario.id);
        }
        var campo = document.getElementById("cal-usuario");
        var valor = campo ? campo.value.trim() : "";
        return valor === "" ? null : valor;
    }

    /** Guarda el id de usuario en sessionStorage para no teclearlo en cada operacion. */
    function recordarUsuario(valor) {
        try {
            if (valor) {
                sessionStorage.setItem("sga.usuarioAuditoria", valor);
            } else {
                sessionStorage.removeItem("sga.usuarioAuditoria");
            }
        } catch (e) {
            // sessionStorage puede estar bloqueado; no es critico.
        }
    }

    /** Recupera el id de usuario recordado en sessionStorage, si lo hay. */
    function usuarioRecordado() {
        try {
            return sessionStorage.getItem("sga.usuarioAuditoria") || "";
        } catch (e) {
            return "";
        }
    }

    /** Cabeceras para POST/PUT/DELETE: agrega X-Usuario-Id solo si hay valor. */
    function cabecerasAuditoria(incluirJson) {
        var cab = {};
        if (incluirJson) {
            cab["Content-Type"] = "application/json";
        }
        var id = idUsuarioAuditoria();
        if (id) {
            cab["X-Usuario-Id"] = id;
        }
        return cab;
    }

    /** Muestra el error de la API en #alerta-global y se asegura de que quede a la vista. */
    function mostrarError(mensaje) {
        sga().mostrarError(mensaje);
        var alerta = document.getElementById("alerta-global");
        if (alerta && alerta.scrollIntoView) {
            alerta.scrollIntoView({ block: "nearest" });
        }
    }

    // -----------------------------------------------------------------
    // Carga del selector de grupos (GET /api/grupos)
    // -----------------------------------------------------------------

    /** Llena el selector de grupos con "Periodo - CodigoAsignatura - Grupo N". */
    function cargarGrupos() {
        var select = document.getElementById("cal-grupo");
        sga().apiFetch("/api/grupos").then(function (grupos) {
            grupos.sort(function (a, b) {
                var p = String(b.periodoCodigo).localeCompare(String(a.periodoCodigo));
                if (p !== 0) { return p; }
                return String(a.asignaturaCodigo).localeCompare(String(b.asignaturaCodigo));
            });
            grupos.forEach(function (g) {
                var op = document.createElement("option");
                op.value = g.idGrupo;
                op.textContent = g.periodoCodigo + " \u00B7 " + g.asignaturaCodigo + " \u00B7 Grupo " + g.numero;
                select.appendChild(op);
            });
        }).catch(function (error) {
            mostrarError("No se pudieron cargar los grupos: " + error.message);
        });
    }

    /** Llena el selector de estudiantes para el modo "Por estudiante" (GET /api/estudiantes). */
    function cargarEstudiantes() {
        var select = document.getElementById("cal-estudiante");
        sga().apiFetch("/api/estudiantes").then(function (estudiantes) {
            estudiantes.forEach(function (e) {
                var op = document.createElement("option");
                op.value = e.id;
                op.textContent = e.apellidos + ", " + e.nombres + " \u00B7 " + e.codigo;
                select.appendChild(op);
            });
        }).catch(function (error) {
            mostrarError("No se pudieron cargar los estudiantes: " + error.message);
        });
    }

    // -----------------------------------------------------------------
    // Consulta del grupo elegido: calificaciones, esquema y definitivas
    // -----------------------------------------------------------------

    /**
     * Al consultar un grupo, carga en paralelo sus calificaciones, su esquema y
     * sus definitivas (GET /api/calificaciones?idGrupo, /grupos/{id}/esquema,
     * /grupos/{id}/definitivas) y refresca tabla, formulario y panel definitiva.
     */
    function consultarGrupo() {
        var id = document.getElementById("cal-grupo").value;
        if (!id) {
            mostrarError("Seleccione un grupo para consultar.");
            return;
        }
        sga().limpiarAlerta();
        grupoActual = id;
        editandoId = null;

        Promise.all([
            sga().apiFetch("/api/calificaciones?idGrupo=" + encodeURIComponent(id)),
            sga().apiFetch("/api/grupos/" + encodeURIComponent(id) + "/esquema"),
            sga().apiFetch("/api/grupos/" + encodeURIComponent(id) + "/definitivas")
        ]).then(function (resultados) {
            var calificaciones = resultados[0] || [];
            esquemaActual = resultados[1] || [];
            definitivasGrupo = resultados[2] || [];

            poblarSelectInscripciones();
            poblarSelectTipos();
            configurarEstadoFormulario();
            limpiarFormulario();
            renderizarCalificaciones(calificaciones);

            // La definitiva por grupo tambien se refresca con lo recien cargado.
            if (modoDefinitiva() === "grupo") {
                renderizarDefinitivas(definitivasGrupo, "grupo");
            }
        }).catch(function (error) {
            mostrarError(error.message);
        });
    }

    /** Busca el nombre del estudiante por idInscripcion dentro de las definitivas. */
    function nombrePorInscripcion(idInscripcion) {
        var fila = definitivasGrupo.find(function (d) { return d.idInscripcion === idInscripcion; });
        return fila ? fila.estudiante : ("Inscripcion " + idInscripcion);
    }

    /** Busca el tipo de evaluacion (nombre y porcentaje) por id dentro del esquema. */
    function textoTipo(idTipo) {
        var it = esquemaActual.find(function (e) { return e.idTipoEvaluacion === idTipo; });
        if (!it) { return "Tipo " + idTipo; }
        return it.tipoEvaluacion + " (" + it.porcentaje + "%)";
    }

    /** Dibuja la tabla de calificaciones del grupo; traduce ids a nombres legibles. */
    function renderizarCalificaciones(lista) {
        var tbody = document.getElementById("cal-tabla-body");
        tbody.innerHTML = "";

        if (!lista || lista.length === 0) {
            var vacio = document.createElement("tr");
            var td = document.createElement("td");
            td.colSpan = 6;
            td.className = "tabla__vacia";
            td.textContent = "Este grupo aun no tiene calificaciones registradas.";
            vacio.appendChild(td);
            tbody.appendChild(vacio);
            return;
        }

        lista.forEach(function (c) {
            var tr = document.createElement("tr");
            agregarCelda(tr, c.id);
            agregarCelda(tr, nombrePorInscripcion(c.idInscripcion));
            agregarCelda(tr, textoTipo(c.idTipoEvaluacion));
            agregarCelda(tr, c.nota);
            agregarCelda(tr, formatearFecha(c.fechaRegistro));
            tr.appendChild(celdaAcciones(c));
            tbody.appendChild(tr);
        });
    }

    /** Crea una celda <td> con texto seguro (textContent, sin innerHTML). */
    function agregarCelda(tr, valor) {
        var td = document.createElement("td");
        td.textContent = (valor === null || valor === undefined) ? "" : String(valor);
        tr.appendChild(td);
        return td;
    }

    /** Celda con los botones Editar y Eliminar de una calificacion. */
    function celdaAcciones(c) {
        var td = document.createElement("td");

        var editar = document.createElement("button");
        editar.type = "button";
        editar.className = "btn btn--borde btn--chico";
        editar.textContent = "Editar";
        editar.addEventListener("click", function () { cargarEnFormulario(c); });

        var eliminar = document.createElement("button");
        eliminar.type = "button";
        eliminar.className = "btn btn--secundario btn--chico";
        eliminar.textContent = "Eliminar";
        eliminar.style.marginLeft = "0.4rem";
        eliminar.addEventListener("click", function () { eliminarCalificacion(c); });

        td.appendChild(editar);
        td.appendChild(eliminar);
        return td;
    }

    /** Formatea la fecha ISO del registro a algo legible; vacia si no hay. */
    function formatearFecha(iso) {
        if (!iso) { return ""; }
        return String(iso).replace("T", " ").substring(0, 16);
    }

    // -----------------------------------------------------------------
    // Formulario de crear / editar calificacion
    // -----------------------------------------------------------------

    /** Llena el selector de inscripciones con "Apellidos, Nombres - codigo" del grupo. */
    function poblarSelectInscripciones() {
        var select = document.getElementById("cal-inscripcion");
        select.innerHTML = "";
        var vacio = document.createElement("option");
        vacio.value = "";
        vacio.textContent = "Seleccione un estudiante";
        select.appendChild(vacio);

        definitivasGrupo.forEach(function (d) {
            var op = document.createElement("option");
            op.value = d.idInscripcion;
            op.textContent = d.estudiante + " \u00B7 " + d.codigoEstudiante;
            select.appendChild(op);
        });
    }

    /** Llena el selector de tipo de evaluacion con "Nombre (porcentaje %)" del esquema. */
    function poblarSelectTipos() {
        var select = document.getElementById("cal-tipo");
        select.innerHTML = "";
        var vacio = document.createElement("option");
        vacio.value = "";
        vacio.textContent = "Seleccione un tipo";
        select.appendChild(vacio);

        esquemaActual.forEach(function (e) {
            var op = document.createElement("option");
            op.value = e.idTipoEvaluacion;
            op.textContent = e.tipoEvaluacion + " (" + e.porcentaje + "%)";
            select.appendChild(op);
        });
    }

    /**
     * Habilita o deshabilita el formulario. Si el grupo no tiene esquema o no
     * tiene inscritos calificables, lo deshabilita con un texto sobrio.
     */
    function configurarEstadoFormulario() {
        var aviso = document.getElementById("cal-form-aviso");
        var controles = document.querySelectorAll("#form-calificacion select, #form-calificacion input, #form-calificacion button");
        var habilitar = esquemaActual.length > 0 && definitivasGrupo.length > 0;

        controles.forEach(function (ctrl) {
            // El campo de usuario de auditoria queda siempre habilitado.
            if (ctrl.id !== "cal-usuario") {
                ctrl.disabled = !habilitar;
            }
        });

        if (habilitar) {
            aviso.textContent = "";
        } else if (esquemaActual.length === 0) {
            aviso.textContent = "El grupo no tiene esquema de evaluacion; no se pueden registrar notas.";
        } else {
            aviso.textContent = "El grupo no tiene estudiantes inscritos calificables.";
        }
    }

    /** Pone el formulario en modo edicion con los valores actuales de la calificacion. */
    function cargarEnFormulario(c) {
        editandoId = c.id;
        document.getElementById("cal-inscripcion").value = String(c.idInscripcion);
        document.getElementById("cal-tipo").value = String(c.idTipoEvaluacion);
        document.getElementById("cal-nota").value = c.nota;
        document.getElementById("cal-guardar").textContent = "Actualizar";
        document.getElementById("cal-cancelar").hidden = false;
    }

    /** Vuelve el formulario a modo creacion (sin valores ni id en edicion). */
    function limpiarFormulario() {
        editandoId = null;
        var insc = document.getElementById("cal-inscripcion");
        var tipo = document.getElementById("cal-tipo");
        if (insc) { insc.value = ""; }
        if (tipo) { tipo.value = ""; }
        document.getElementById("cal-nota").value = "";
        document.getElementById("cal-guardar").textContent = "Guardar";
        document.getElementById("cal-cancelar").hidden = true;
    }

    /**
     * Crea (POST) o actualiza (PUT) una calificacion segun editandoId. Solo valida
     * que los campos obligatorios no esten vacios; el rango de la nota y el resto
     * de reglas las aplica la base y su mensaje se muestra tal cual.
     */
    function guardarCalificacion(evento) {
        evento.preventDefault();
        sga().limpiarAlerta();

        var idInscripcion = document.getElementById("cal-inscripcion").value;
        var idTipo = document.getElementById("cal-tipo").value;
        var nota = document.getElementById("cal-nota").value.trim();

        if (!idInscripcion || !idTipo || nota === "") {
            mostrarError("Complete inscripcion, tipo de evaluacion y nota.");
            return;
        }

        var cuerpo = {
            idInscripcion: Number(idInscripcion),
            idTipoEvaluacion: Number(idTipo),
            nota: Number(nota)
        };

        recordarUsuario(idUsuarioAuditoria());

        var url = "/api/calificaciones";
        var metodo = "POST";
        if (editandoId !== null) {
            url = "/api/calificaciones/" + encodeURIComponent(editandoId);
            metodo = "PUT";
        }

        sga().apiFetch(url, {
            method: metodo,
            headers: cabecerasAuditoria(true),
            body: JSON.stringify(cuerpo)
        }).then(function () {
            sga().mostrarExito(editandoId !== null ? "Calificacion actualizada." : "Calificacion registrada.");
            // La definitiva cambia al registrar una nota: se recarga todo el grupo.
            consultarGrupo();
        }).catch(function (error) {
            mostrarError(error.message);
        });
    }

    /** Elimina una calificacion (DELETE) tras confirmar; refresca tabla y definitiva. */
    function eliminarCalificacion(c) {
        if (!window.confirm("Eliminar la calificacion " + c.id + "?")) {
            return;
        }
        sga().limpiarAlerta();
        recordarUsuario(idUsuarioAuditoria());

        sga().apiFetch("/api/calificaciones/" + encodeURIComponent(c.id), {
            method: "DELETE",
            headers: cabecerasAuditoria(false)
        }).then(function () {
            sga().mostrarExito("Calificacion eliminada.");
            consultarGrupo();
        }).catch(function (error) {
            mostrarError(error.message);
        });
    }

    // -----------------------------------------------------------------
    // Panel de definitiva ponderada (por grupo / por estudiante)
    // -----------------------------------------------------------------

    /** Devuelve el modo activo del panel de definitiva: "grupo" o "estudiante". */
    function modoDefinitiva() {
        var botonGrupo = document.getElementById("cal-modo-grupo");
        return botonGrupo.getAttribute("aria-pressed") === "true" ? "grupo" : "estudiante";
    }

    /** Alterna el modo del panel y muestra u oculta el selector de estudiante. */
    function cambiarModo(modo) {
        document.getElementById("cal-modo-grupo").setAttribute("aria-pressed", String(modo === "grupo"));
        document.getElementById("cal-modo-estudiante").setAttribute("aria-pressed", String(modo === "estudiante"));
        document.getElementById("cal-estudiante-campo").hidden = (modo !== "estudiante");
        actualizarCabeceraDefinitiva(modo);
        consultarDefinitiva();
    }

    /** Ajusta el encabezado de la primera columna segun el modo (Estudiante o Asignatura). */
    function actualizarCabeceraDefinitiva(modo) {
        document.getElementById("def-col-principal").textContent =
            (modo === "grupo") ? "Estudiante" : "Asignatura (periodo)";
    }

    /**
     * Consulta las definitivas segun el modo: por grupo (/grupos/{id}/definitivas)
     * o por estudiante (/estudiantes/{id}/definitivas) y dibuja la tabla.
     */
    function consultarDefinitiva() {
        var modo = modoDefinitiva();
        sga().limpiarAlerta();

        if (modo === "grupo") {
            if (!grupoActual) {
                renderizarDefinitivas([], "grupo");
                return;
            }
            sga().apiFetch("/api/grupos/" + encodeURIComponent(grupoActual) + "/definitivas")
                .then(function (filas) { renderizarDefinitivas(filas || [], "grupo"); })
                .catch(function (error) { mostrarError(error.message); });
        } else {
            var idEst = document.getElementById("cal-estudiante").value;
            if (!idEst) {
                renderizarDefinitivas([], "estudiante");
                return;
            }
            sga().apiFetch("/api/estudiantes/" + encodeURIComponent(idEst) + "/definitivas")
                .then(function (filas) { renderizarDefinitivas(filas || [], "estudiante"); })
                .catch(function (error) { mostrarError(error.message); });
        }
    }

    /** Dibuja la tabla de definitivas; primera columna segun el modo. */
    function renderizarDefinitivas(lista, modo) {
        var tbody = document.getElementById("def-tabla-body");
        tbody.innerHTML = "";

        if (!lista || lista.length === 0) {
            var vacio = document.createElement("tr");
            var td = document.createElement("td");
            td.colSpan = 5;
            td.className = "tabla__vacia";
            td.textContent = (modo === "grupo")
                ? "Elija un grupo con esquema e inscritos para ver sus definitivas."
                : "Elija un estudiante para ver sus definitivas.";
            vacio.appendChild(td);
            tbody.appendChild(vacio);
            return;
        }

        lista.forEach(function (d) {
            var tr = document.createElement("tr");

            // Columna principal: estudiante (modo grupo) o asignatura + periodo (modo estudiante).
            if (modo === "grupo") {
                agregarCelda(tr, d.estudiante);
            } else {
                agregarCelda(tr, d.asignaturaCodigo + " \u00B7 " + d.asignaturaNombre + " (" + d.periodo + ")");
            }

            tr.appendChild(celdaBarra(d.porcentajeEvaluado));
            agregarCelda(tr, d.notaAcumulada);
            // Promedio ponderado null: un guion, no un cero.
            agregarCelda(tr, d.promedioPonderado === null ? "\u2014" : d.promedioPonderado);
            tr.appendChild(celdaDefinitiva(d.definitiva));

            tbody.appendChild(tr);
        });
    }

    /** Celda con la barra fina de porcentaje evaluado (vinotinto sobre crema). */
    function celdaBarra(porcentaje) {
        var td = document.createElement("td");
        var pct = Number(porcentaje) || 0;

        var caja = document.createElement("div");
        caja.className = "cal-barra";

        var pista = document.createElement("div");
        pista.className = "cal-barra__pista";
        var relleno = document.createElement("div");
        relleno.className = "cal-barra__relleno";
        relleno.style.width = pct + "%";
        pista.appendChild(relleno);

        var valor = document.createElement("span");
        valor.className = "cal-barra__valor";
        valor.textContent = pct + "%";

        caja.appendChild(pista);
        caja.appendChild(valor);
        td.appendChild(caja);
        return td;
    }

    /** Celda de la definitiva: el valor, o "En curso" cuando es null (no un cero). */
    function celdaDefinitiva(definitiva) {
        var td = document.createElement("td");
        if (definitiva === null || definitiva === undefined) {
            var span = document.createElement("span");
            span.className = "cal-encurso";
            span.textContent = "En curso";
            td.appendChild(span);
        } else {
            td.textContent = String(definitiva);
        }
        return td;
    }

    // -----------------------------------------------------------------
    // Inicio
    // -----------------------------------------------------------------

    /** Conecta los eventos de la pantalla y carga los selectores iniciales. */
    function iniciar() {
        // Si no existe la seccion (otra pagina), no hace nada.
        if (!document.getElementById("vista-calificaciones")) {
            return;
        }

        cargarGrupos();
        cargarEstudiantes();

        // Restaura el id de usuario de auditoria recordado en la sesion.
        var campoUsuario = document.getElementById("cal-usuario");
        if (campoUsuario) {
            campoUsuario.value = usuarioRecordado();
            campoUsuario.addEventListener("change", function () {
                recordarUsuario(campoUsuario.value.trim());
            });
        }

        document.getElementById("cal-consultar").addEventListener("click", consultarGrupo);
        document.getElementById("form-calificacion").addEventListener("submit", guardarCalificacion);
        document.getElementById("cal-cancelar").addEventListener("click", function () {
            limpiarFormulario();
        });

        document.getElementById("cal-modo-grupo").addEventListener("click", function () { cambiarModo("grupo"); });
        document.getElementById("cal-modo-estudiante").addEventListener("click", function () { cambiarModo("estudiante"); });
        document.getElementById("cal-estudiante").addEventListener("change", consultarDefinitiva);
    }

    document.addEventListener("DOMContentLoaded", iniciar);
})();
