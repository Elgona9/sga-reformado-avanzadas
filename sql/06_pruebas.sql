-- =====================================================================
-- Proyecto Final - Entrega 2 · Sistema de Gestión Académica Reformado
-- Archivo 06_pruebas.sql · Pruebas del Frente A (Inscripciones)
-- Ejecutar después de 01_create.sql .. 05_indices.sql, con los datos de
-- 02_datos.sql (periodo 2026-3: g10 EnCurso, g14..g17 con fechas en CURRENT_DATE)
-- Requiere PostgreSQL 14+ (probado para 16)
--
-- Cómo funciona
--   * Cada prueba es un bloque anónimo DO con su propia lógica y su propia limpieza.
--   * Imprime con RAISE NOTICE "[PRUEBA n] PASO" o "[PRUEBA n] FALLO: motivo" y guarda
--     el resultado en la tabla temporal _pruebas_resultado, que se consulta al final.
--   * Idempotente: cada prueba borra lo que insertó (inscripciones y filas de bitácora
--     posteriores al máximo id_bitacora que había al empezar el bloque) y restaura lo
--     que modificó. Además, si una prueba falla, el EXCEPTION del bloque revierte
--     automáticamente todos los cambios de ese bloque, así que la semilla no queda
--     contaminada ni siquiera en el peor caso.
--   * Un error dentro de un BEGIN ... EXCEPTION interno deshace todo lo que hizo esa
--     sub-transacción (savepoint implícito). Eso es lo que permite comprobar el rollback
--     del procedimiento: tras capturar la excepción no deben quedar ni la inscripción ni
--     la fila de bitácora.
--   * Los ASSERT requieren plpgsql.check_asserts = on (valor por defecto).
--   * Los mensajes exactos de los RAISE de pr_inscribir_estudiante no se comparan: cada
--     prueba exige que se lance una excepción, que el estado quede intacto y muestra el
--     mensaje en consola para revisarlo. Si se desea, se puede endurecer con ILIKE.
--   * Lo único que no se revierte son los valores de las secuencias (los id nuevos de
--     inscripcion y bitacora avanzan); no afecta a los datos.
-- =====================================================================


-- =====================================================================
-- 0 · Preparación: resultados y foto de la semilla
-- =====================================================================
-- Qué hace: crea dos tablas temporales (solo viven en esta sesión). _pruebas_resultado
--   acumula el veredicto de cada prueba; _pruebas_base guarda conteos y fechas de g16
--   para comprobar al final que la base quedó igual.
-- Cuándo se ejecuta: una vez, al principio del script. Se recrean si ya existían.
-- Por qué: el RAISE NOTICE se pierde si la consola no muestra mensajes; la tabla da un
--   resumen verificable con un SELECT.
DROP TABLE IF EXISTS _pruebas_resultado;
DROP TABLE IF EXISTS _pruebas_base;
CREATE TEMP TABLE _pruebas_resultado (prueba INT, ok BOOLEAN, detalle TEXT);
CREATE TEMP TABLE _pruebas_base AS
SELECT (SELECT COUNT(*) FROM inscripcion)   AS inscripciones,
       (SELECT COUNT(*) FROM calificacion)  AS calificaciones,
       (SELECT COUNT(*) FROM bitacora)      AS bitacora,
       (SELECT fecha_inicio_inscripcion FROM grupo WHERE id_grupo = 16) AS g16_inicio,
       (SELECT fecha_fin_inscripcion    FROM grupo WHERE id_grupo = 16) AS g16_fin;


-- =====================================================================
-- PRUEBA 1 · Éxito + auditoría (RF-09)
-- =====================================================================
-- Regla: un estudiante activo puede inscribirse en un grupo 'Abierto', con inscripción
--   vigente, cupo disponible y sin traslapes. El procedimiento inserta la fila y la
--   audita en bitacora.
-- Se ejecuta: CALL pr_inscribir_estudiante(7, 16). El estudiante 7 no tiene inscripciones
--   en g16 (vacío, Abierto, Mar/Jue 11:00-13:00).
-- Esperado: inscripcion queda en 'Inscrito' y bitacora tiene una fila con
--   accion = 'INSCRIPCION', entidad = 'inscripcion' e id_entidad = id de la inscripción.
-- Por qué: es el camino feliz; las demás pruebas se contrastan con él.
-- Limpieza: borra la inscripción y las filas de bitácora creadas en este bloque.
DO $$
DECLARE
    v_base BIGINT;
    v_id   INT;
    v_est  VARCHAR;
BEGIN
    IF EXISTS (SELECT 1 FROM inscripcion WHERE id_estudiante = 7 AND id_grupo = 16) THEN
        RAISE EXCEPTION 'Precondición: el estudiante 7 ya tiene inscripción en g16 (semilla modificada)';
    END IF;
    SELECT COALESCE(MAX(id_bitacora), 0) INTO v_base FROM bitacora;

    CALL pr_inscribir_estudiante(7, 16);

    SELECT id_inscripcion, estado INTO v_id, v_est
    FROM inscripcion WHERE id_estudiante = 7 AND id_grupo = 16;
    ASSERT v_id IS NOT NULL, 'No se creó la inscripción';
    ASSERT v_est = 'Inscrito', format('Estado esperado Inscrito, se obtuvo %s', v_est);
    ASSERT EXISTS (SELECT 1 FROM bitacora
                   WHERE id_bitacora > v_base AND accion = 'INSCRIPCION'
                     AND entidad = 'inscripcion' AND id_entidad = v_id::text),
           'La bitácora no registró INSCRIPCION para la inscripción creada';

    DELETE FROM bitacora WHERE id_bitacora > v_base;
    DELETE FROM inscripcion WHERE id_inscripcion = v_id;

    INSERT INTO _pruebas_resultado VALUES (1, TRUE, 'Inscrito y auditado en bitácora');
    RAISE NOTICE '[PRUEBA 1] PASO: inscripción % creada en estado Inscrito y auditada', v_id;
EXCEPTION WHEN OTHERS THEN
    INSERT INTO _pruebas_resultado VALUES (1, FALSE, SQLERRM);
    RAISE NOTICE '[PRUEBA 1] FALLO: % (SQLSTATE %)', SQLERRM, SQLSTATE;
END $$;


-- =====================================================================
-- PRUEBA 2 · Cupo máximo (RN-21) + rollback
-- =====================================================================
-- Regla: no se puede superar el cupo máximo del grupo.
-- Se ejecuta: CALL pr_inscribir_estudiante(7, 16 -> 15). g15 tiene cupo 3 y ya tiene
--   3 'Inscrito' (estudiantes 2, 3 y 4), más el estudiante 20 'EnEspera'.
-- Esperado: el procedimiento lanza una excepción (RAISE); los 'Inscrito' de g15 siguen
--   siendo 3; no existe fila (7, 15) y bitacora no recibió ninguna fila nueva.
-- Por qué: demuestra que la validación de cupo bloquea y que el procedimiento es
--   atómico: nada de lo que alcanzó a hacer antes del error persiste.
-- Limpieza: no queda nada que limpiar (si algo quedara, el bloque lo revertiría).
DO $$
DECLARE
    v_base   BIGINT;
    v_antes  INT;
    v_error  BOOLEAN := FALSE;
    v_estado TEXT;
    v_msg    TEXT;
BEGIN
    SELECT COALESCE(MAX(id_bitacora), 0) INTO v_base FROM bitacora;
    SELECT COUNT(*) INTO v_antes FROM inscripcion WHERE id_grupo = 15 AND estado = 'Inscrito';
    ASSERT v_antes = 3, format('Precondición: g15 debía tener 3 inscritos y tiene %s', v_antes);

    BEGIN
        CALL pr_inscribir_estudiante(7, 15);
    EXCEPTION WHEN OTHERS THEN
        v_error := TRUE; v_estado := SQLSTATE; v_msg := SQLERRM;
    END;

    ASSERT v_error, 'Se esperaba una excepción por cupo lleno y la inscripción pasó';
    ASSERT (SELECT COUNT(*) FROM inscripcion WHERE id_grupo = 15 AND estado = 'Inscrito') = 3,
           'El conteo de Inscrito en g15 cambió';
    ASSERT NOT EXISTS (SELECT 1 FROM inscripcion WHERE id_estudiante = 7 AND id_grupo = 15),
           'Quedó una fila (7, 15) pese al error';
    ASSERT NOT EXISTS (SELECT 1 FROM bitacora WHERE id_bitacora > v_base),
           'Quedó una fila en bitácora pese al error (no hubo rollback)';

    INSERT INTO _pruebas_resultado VALUES (2, TRUE, v_msg);
    RAISE NOTICE '[PRUEBA 2] PASO: rechazada (SQLSTATE %), g15 sigue con 3 inscritos, sin bitácora. Mensaje: %', v_estado, v_msg;
EXCEPTION WHEN OTHERS THEN
    INSERT INTO _pruebas_resultado VALUES (2, FALSE, SQLERRM);
    RAISE NOTICE '[PRUEBA 2] FALLO: % (SQLSTATE %)', SQLERRM, SQLSTATE;
END $$;


-- =====================================================================
-- PRUEBA 3 · Traslape de horario del estudiante (RN-22) + rollback
-- =====================================================================
-- Regla: un estudiante no puede inscribirse en un grupo cuyo horario se cruce con el de
--   otro grupo en el que ya está 'Inscrito' del mismo periodo.
-- Se ejecuta: se busca un estudiante activo, 'Inscrito' en g10 (Lun/Mié 07:00-09:00) y
--   sin fila en g17; se intenta inscribirlo en g17 (Lun 07:00-09:00 y Jue 14:00-16:00).
-- Esperado: excepción de traslape; no queda fila (estudiante, g17) ni bitácora nueva.
-- Por qué: g17 existe en la semilla justamente para provocar este choque con g10. El
--   estudiante se consulta en lugar de fijarlo para no depender de los datos exactos.
-- Limpieza: no queda nada que limpiar.
DO $$
DECLARE
    v_base  BIGINT;
    v_est   INT;
    v_error BOOLEAN := FALSE;
    v_msg   TEXT;
BEGIN
    SELECT COALESCE(MAX(id_bitacora), 0) INTO v_base FROM bitacora;

    SELECT i.id_estudiante INTO v_est
    FROM inscripcion i
    JOIN estudiante e ON e.id_estudiante = i.id_estudiante
    JOIN usuario u ON u.id_usuario = e.id_usuario
    WHERE i.id_grupo = 10 AND i.estado = 'Inscrito' AND u.estado = 'Activo'
      AND NOT EXISTS (SELECT 1 FROM inscripcion x
                      WHERE x.id_estudiante = i.id_estudiante AND x.id_grupo = 17)
    ORDER BY i.id_estudiante LIMIT 1;
    IF v_est IS NULL THEN
        RAISE EXCEPTION 'Precondición: no hay un estudiante activo Inscrito en g10 sin fila en g17';
    END IF;

    BEGIN
        CALL pr_inscribir_estudiante(v_est, 17);
    EXCEPTION WHEN OTHERS THEN
        v_error := TRUE; v_msg := SQLERRM;
    END;

    ASSERT v_error, format('Se esperaba traslape y el estudiante %s quedó inscrito en g17', v_est);
    ASSERT NOT EXISTS (SELECT 1 FROM inscripcion WHERE id_estudiante = v_est AND id_grupo = 17),
           'Quedó una fila en g17 pese al traslape';
    ASSERT NOT EXISTS (SELECT 1 FROM bitacora WHERE id_bitacora > v_base),
           'Quedó una fila en bitácora pese al error (no hubo rollback)';

    INSERT INTO _pruebas_resultado VALUES (3, TRUE, v_msg);
    RAISE NOTICE '[PRUEBA 3] PASO: estudiante % rechazado en g17 por traslape con g10. Mensaje: %', v_est, v_msg;
EXCEPTION WHEN OTHERS THEN
    INSERT INTO _pruebas_resultado VALUES (3, FALSE, SQLERRM);
    RAISE NOTICE '[PRUEBA 3] FALLO: % (SQLSTATE %)', SQLERRM, SQLSTATE;
END $$;


-- =====================================================================
-- PRUEBA 4 · Grupo no abierto (RN-19) + rollback
-- =====================================================================
-- Regla: solo se inscribe en grupos en estado 'Abierto'.
-- Se ejecuta: CALL pr_inscribir_estudiante(7, 10). g10 está 'EnCurso'.
-- Esperado: excepción; el número de filas de inscripcion de (7, g10) no cambia y
--   bitacora no recibe filas nuevas.
-- Por qué: verifica que un grupo que ya empezó no admite inscripciones nuevas.
-- Limpieza: no queda nada que limpiar.
DO $$
DECLARE
    v_base  BIGINT;
    v_antes INT;
    v_error BOOLEAN := FALSE;
    v_msg   TEXT;
BEGIN
    SELECT COALESCE(MAX(id_bitacora), 0) INTO v_base FROM bitacora;
    ASSERT (SELECT estado FROM grupo WHERE id_grupo = 10) = 'EnCurso',
           'Precondición: g10 debía estar EnCurso';
    SELECT COUNT(*) INTO v_antes FROM inscripcion WHERE id_estudiante = 7 AND id_grupo = 10;

    BEGIN
        CALL pr_inscribir_estudiante(7, 10);
    EXCEPTION WHEN OTHERS THEN
        v_error := TRUE; v_msg := SQLERRM;
    END;

    ASSERT v_error, 'Se esperaba una excepción por grupo no abierto y la inscripción pasó';
    ASSERT (SELECT COUNT(*) FROM inscripcion WHERE id_estudiante = 7 AND id_grupo = 10) = v_antes,
           'Cambió el número de filas de (7, g10)';
    ASSERT NOT EXISTS (SELECT 1 FROM bitacora WHERE id_bitacora > v_base),
           'Quedó una fila en bitácora pese al error (no hubo rollback)';

    INSERT INTO _pruebas_resultado VALUES (4, TRUE, v_msg);
    RAISE NOTICE '[PRUEBA 4] PASO: g10 (EnCurso) rechazó la inscripción. Mensaje: %', v_msg;
EXCEPTION WHEN OTHERS THEN
    INSERT INTO _pruebas_resultado VALUES (4, FALSE, SQLERRM);
    RAISE NOTICE '[PRUEBA 4] FALLO: % (SQLSTATE %)', SQLERRM, SQLSTATE;
END $$;


-- =====================================================================
-- PRUEBA 5 · Ventana de inscripción cerrada (RN-20)
-- =====================================================================
-- Regla: la inscripción solo es válida si CURRENT_DATE está dentro de
--   [fecha_inicio_inscripcion, fecha_fin_inscripcion] del grupo.
-- Se ejecuta: se cierra temporalmente la ventana de g16 poniendo fecha_fin_inscripcion =
--   CURRENT_DATE - 1 (y fecha_inicio = la menor entre la original y CURRENT_DATE - 1, para
--   no violar un posible CHECK fin >= inicio), se intenta inscribir al estudiante 8 y se
--   restauran las fechas originales.
-- Esperado: vw_cupos_grupo marca inscripcion_vigente = FALSE, la inscripción falla, no
--   queda fila (8, 16) ni bitácora nueva, y las fechas de g16 quedan como estaban.
-- Por qué: g16 está Abierto, así que lo único que puede rechazar la inscripción es la
--   ventana de fechas; aísla RN-20 de RN-19.
-- Limpieza: restaura las fechas de g16 (y el bloque entero se revierte si algo falla).
DO $$
DECLARE
    v_base  BIGINT;
    v_ini   DATE;
    v_fin   DATE;
    v_error BOOLEAN := FALSE;
    v_msg   TEXT;
BEGIN
    SELECT COALESCE(MAX(id_bitacora), 0) INTO v_base FROM bitacora;
    SELECT fecha_inicio_inscripcion, fecha_fin_inscripcion INTO v_ini, v_fin
    FROM grupo WHERE id_grupo = 16;
    ASSERT NOT EXISTS (SELECT 1 FROM inscripcion WHERE id_estudiante = 8 AND id_grupo = 16),
           'Precondición: el estudiante 8 ya tiene inscripción en g16';

    UPDATE grupo
       SET fecha_inicio_inscripcion = LEAST(v_ini, CURRENT_DATE - 1),
           fecha_fin_inscripcion    = CURRENT_DATE - 1
     WHERE id_grupo = 16;
    ASSERT (SELECT inscripcion_vigente FROM vw_cupos_grupo WHERE id_grupo = 16) = FALSE,
           'La ventana debía estar cerrada (inscripcion_vigente = FALSE)';

    BEGIN
        CALL pr_inscribir_estudiante(8, 16);
    EXCEPTION WHEN OTHERS THEN
        v_error := TRUE; v_msg := SQLERRM;
    END;

    UPDATE grupo
       SET fecha_inicio_inscripcion = v_ini, fecha_fin_inscripcion = v_fin
     WHERE id_grupo = 16;

    ASSERT v_error, 'Se esperaba una excepción por ventana cerrada y la inscripción pasó';
    ASSERT NOT EXISTS (SELECT 1 FROM inscripcion WHERE id_estudiante = 8 AND id_grupo = 16),
           'Quedó una fila (8, 16) pese al error';
    ASSERT NOT EXISTS (SELECT 1 FROM bitacora WHERE id_bitacora > v_base),
           'Quedó una fila en bitácora pese al error (no hubo rollback)';
    ASSERT (SELECT fecha_inicio_inscripcion = v_ini AND fecha_fin_inscripcion = v_fin
            FROM grupo WHERE id_grupo = 16), 'No se restauraron las fechas originales de g16';

    INSERT INTO _pruebas_resultado VALUES (5, TRUE, v_msg);
    RAISE NOTICE '[PRUEBA 5] PASO: ventana cerrada rechazó la inscripción y g16 recuperó sus fechas. Mensaje: %', v_msg;
EXCEPTION WHEN OTHERS THEN
    INSERT INTO _pruebas_resultado VALUES (5, FALSE, SQLERRM);
    RAISE NOTICE '[PRUEBA 5] FALLO: % (SQLSTATE %)', SQLERRM, SQLSTATE;
END $$;


-- =====================================================================
-- PRUEBA 6 · Retiro y reinscripción (RF-09)
-- =====================================================================
-- Regla: retirar una inscripción conserva la fila (estado 'Retirado') y libera el
--   horario; inscribirse de nuevo en el mismo grupo reactiva esa misma fila.
-- Se ejecuta (autocontenida, no depende de la prueba 1):
--   1) CALL pr_inscribir_estudiante(7, 16) y se cuentan los bloques del estudiante 7 en
--      vw_horario_estudiante para g16 (Mar y Jue: 2 bloques).
--   2) UPDATE ... estado = 'Retirado' (lo mismo que hace PUT /api/inscripciones/{id}/retirar).
--   3) CALL pr_inscribir_estudiante(7, 16) otra vez.
-- Esperado: tras el retiro la vista no muestra bloques de g16 para el estudiante 7; tras
--   reinscribir vuelve a 'Inscrito' con el mismo id_inscripcion, hay una sola fila (7, 16)
--   y los bloques reaparecen. No se compara fecha_inscripcion porque now() es constante
--   dentro de una transacción.
-- Por qué: valida UNIQUE (id_estudiante, id_grupo) + reactivación y que el horario
--   personal depende solo de las inscripciones 'Inscrito'.
-- Limpieza: borra la inscripción y la bitácora creadas.
DO $$
DECLARE
    v_base    BIGINT;
    v_id      INT;
    v_id2     INT;
    v_estado  TEXT;
    v_bloques INT;
BEGIN
    ASSERT NOT EXISTS (SELECT 1 FROM inscripcion WHERE id_estudiante = 7 AND id_grupo = 16),
           'Precondición: el estudiante 7 ya tiene inscripción en g16';
    SELECT COALESCE(MAX(id_bitacora), 0) INTO v_base FROM bitacora;

    CALL pr_inscribir_estudiante(7, 16);
    SELECT id_inscripcion INTO v_id FROM inscripcion WHERE id_estudiante = 7 AND id_grupo = 16;
    SELECT COUNT(*) INTO v_bloques FROM vw_horario_estudiante WHERE id_estudiante = 7 AND id_grupo = 16;
    ASSERT v_bloques > 0, 'Inscrito, el estudiante 7 debía tener bloques de g16 en su horario';

    UPDATE inscripcion SET estado = 'Retirado' WHERE id_inscripcion = v_id;
    ASSERT (SELECT COUNT(*) FROM vw_horario_estudiante WHERE id_estudiante = 7 AND id_grupo = 16) = 0,
           'Retirado, los bloques de g16 debían desaparecer del horario';

    CALL pr_inscribir_estudiante(7, 16);
    SELECT id_inscripcion, estado INTO v_id2, v_estado
    FROM inscripcion WHERE id_estudiante = 7 AND id_grupo = 16;
    ASSERT v_id2 = v_id, format('Se esperaba reactivar la inscripción %s y quedó %s', v_id, v_id2);
    ASSERT v_estado = 'Inscrito', format('Estado esperado Inscrito tras reinscribir, se obtuvo %s', v_estado);
    ASSERT (SELECT COUNT(*) FROM inscripcion WHERE id_estudiante = 7 AND id_grupo = 16) = 1,
           'Debe existir una sola fila (7, 16)';
    ASSERT (SELECT COUNT(*) FROM vw_horario_estudiante WHERE id_estudiante = 7 AND id_grupo = 16) = v_bloques,
           'Los bloques de g16 debían reaparecer en el horario';

    DELETE FROM bitacora WHERE id_bitacora > v_base;
    DELETE FROM inscripcion WHERE id_inscripcion = v_id;

    INSERT INTO _pruebas_resultado VALUES (6, TRUE, 'Retiro libera horario; reinscripción reactiva la misma fila');
    RAISE NOTICE '[PRUEBA 6] PASO: inscripción % retirada y reactivada (% bloques de horario)', v_id, v_bloques;
EXCEPTION WHEN OTHERS THEN
    INSERT INTO _pruebas_resultado VALUES (6, FALSE, SQLERRM);
    RAISE NOTICE '[PRUEBA 6] FALLO: % (SQLSTATE %)', SQLERRM, SQLSTATE;
END $$;


-- =====================================================================
-- PRUEBA 7 · Integridad referencial: ON DELETE RESTRICT
-- =====================================================================
-- Regla: calificacion referencia inscripcion(id_inscripcion) con ON DELETE RESTRICT; no
--   se puede borrar una inscripción que ya tiene notas.
-- Se ejecuta: DELETE FROM inscripcion WHERE id_inscripcion = 1 (tiene notas en 02_datos.sql).
-- Esperado: foreign_key_violation (SQLSTATE 23503); la inscripción 1 y sus calificaciones
--   siguen intactas. La API traduce este error a HTTP 409.
-- Por qué: protege el historial académico; una nota nunca puede quedar huérfana.
-- Limpieza: ninguna; si el DELETE pasara por error, el bloque lo revierte.
DO $$
DECLARE
    v_notas INT;
    v_error BOOLEAN := FALSE;
BEGIN
    SELECT COUNT(*) INTO v_notas FROM calificacion WHERE id_inscripcion = 1;
    ASSERT v_notas > 0, 'Precondición: la inscripción 1 debía tener calificaciones';

    BEGIN
        DELETE FROM inscripcion WHERE id_inscripcion = 1;
    EXCEPTION WHEN foreign_key_violation THEN
        v_error := TRUE;
    END;

    ASSERT v_error, 'Se esperaba foreign_key_violation (23503) y el DELETE pasó';
    ASSERT EXISTS (SELECT 1 FROM inscripcion WHERE id_inscripcion = 1), 'La inscripción 1 desapareció';
    ASSERT (SELECT COUNT(*) FROM calificacion WHERE id_inscripcion = 1) = v_notas,
           'Cambió el número de calificaciones de la inscripción 1';

    INSERT INTO _pruebas_resultado VALUES (7, TRUE, 'DELETE bloqueado por FK RESTRICT (23503)');
    RAISE NOTICE '[PRUEBA 7] PASO: DELETE bloqueado (23503), inscripción 1 y sus % notas intactas', v_notas;
EXCEPTION WHEN OTHERS THEN
    INSERT INTO _pruebas_resultado VALUES (7, FALSE, SQLERRM);
    RAISE NOTICE '[PRUEBA 7] FALLO: % (SQLSTATE %)', SQLERRM, SQLSTATE;
END $$;


-- =====================================================================
-- Cierre · La semilla quedó intacta
-- =====================================================================
-- Qué hace: compara los conteos de inscripcion, calificacion y bitacora y las fechas de
--   g16 contra la foto tomada en la sección 0.
-- Cuándo se ejecuta: después de las 7 pruebas.
-- Por qué: es la garantía de idempotencia; el script puede correrse tantas veces como
--   se quiera sin ensuciar la base.
DO $$
DECLARE
    b _pruebas_base%ROWTYPE;
BEGIN
    SELECT * INTO b FROM _pruebas_base;
    ASSERT (SELECT COUNT(*) FROM inscripcion)  = b.inscripciones,  'Cambió el número de inscripciones';
    ASSERT (SELECT COUNT(*) FROM calificacion) = b.calificaciones, 'Cambió el número de calificaciones';
    ASSERT (SELECT COUNT(*) FROM bitacora)     = b.bitacora,       'Cambió el número de filas de bitácora';
    ASSERT (SELECT fecha_inicio_inscripcion = b.g16_inicio AND fecha_fin_inscripcion = b.g16_fin
            FROM grupo WHERE id_grupo = 16),                       'Cambiaron las fechas de g16';
    RAISE NOTICE '[CIERRE] PASO: la base semilla quedó intacta';
EXCEPTION WHEN OTHERS THEN
    RAISE NOTICE '[CIERRE] FALLO: %', SQLERRM;
END $$;

-- Resumen final (esta consulta es la que muestra la rejilla de resultados en pgAdmin)
SELECT prueba,
       CASE WHEN ok THEN 'PASO' ELSE 'FALLO' END AS resultado,
       detalle
FROM _pruebas_resultado
ORDER BY prueba;