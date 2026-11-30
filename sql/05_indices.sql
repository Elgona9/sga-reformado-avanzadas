-- =====================================================================
-- Proyecto Final - Entrega 2 · Sistema de Gestión Académica Reformado
-- Archivo 05_indices.sql · Índices de rendimiento e integridad referencial (R7)
-- Ejecutar después de 01_create.sql, 02_datos.sql, 03_procedimientos_triggers.sql
-- y 04_vistas.sql
-- Motor: PostgreSQL 14+ · Se puede ejecutar varias veces
--
-- Nota de diseño: en PostgreSQL las restricciones PRIMARY KEY y UNIQUE ya
-- crean índices B-tree que cubren búsquedas por su columna inicial (por
-- ejemplo, uq_horario_grupo_dia_hora ya cubre id_grupo y
-- uq_inscripcion_estudiante_grupo ya cubre id_estudiante). Aquí solo se
-- definen índices sobre llaves foráneas y filtros compuestos no cubiertos.
-- =====================================================================


-- ---------------------------------------------------------------------
-- 1. MÓDULO DE INSCRIPCIONES Y HORARIOS (Frente A · R7, RN-15, RN-16, RN-21)
-- ---------------------------------------------------------------------

-- Acelera el conteo de estudiantes activos por grupo (WHERE id_grupo = ? AND
-- estado = 'Inscrito') ejecutado dentro de pr_inscribir_estudiante, el trigger
-- de cupo máximo (trg_insc_rn21_cupo), la vista vw_cupos_grupo y la subconsulta
-- correlacionada de grupos sobre el promedio (R5). No es redundante porque
-- uq_inscripcion_estudiante_grupo tiene a id_estudiante como columna líder.
CREATE INDEX IF NOT EXISTS ix_inscripcion_grupo
    ON inscripcion (id_grupo, estado);

-- Acelera la detección de traslapes horarios de un docente dentro de un mismo
-- periodo académico en el trigger trg_horario_rn15_docente / trg_grupo_rn15_docente
-- (JOIN grupo g2 ON g2.id_docente = ... AND g2.id_periodo = ...), además de
-- optimizar el reporte de rendimiento por docente (fn_reporte_rendimiento_asignatura).
CREATE INDEX IF NOT EXISTS ix_grupo_docente_periodo
    ON grupo (id_docente, id_periodo);

-- Acelera la validación de disponibilidad de aulas/laboratorios en un mismo
-- periodo dentro del trigger trg_horario_rn16_espacio / trg_grupo_rn16_espacio
-- (JOIN grupo g2 ON g2.id_espacio = ... AND g2.id_periodo = ...), evitando
-- recorridos secuenciales sobre grupo al programar o editar horarios.
CREATE INDEX IF NOT EXISTS ix_grupo_espacio_periodo
    ON grupo (id_espacio, id_periodo);


-- ---------------------------------------------------------------------
-- 2. CATÁLOGOS ACADÉMICOS E INTEGRIDAD REFERENCIAL (ON DELETE RESTRICT)
-- ---------------------------------------------------------------------

-- Optimiza el JOIN entre estudiante y programa en EstudianteRepository.listar()
-- y evita un escaneo completo de la tabla estudiante cuando PostgreSQL verifica
-- la regla ON DELETE RESTRICT al intentar eliminar un programa académico.
CREATE INDEX IF NOT EXISTS ix_estudiante_programa
    ON estudiante (id_programa);

-- Evita recorridos secuenciales sobre esquema_evaluacion al verificar la
-- integridad referencial ON DELETE RESTRICT cuando se intenta eliminar un
-- registro de tipo_evaluacion (no cubierto por uq_esquema_grupo_tipo, cuya
-- columna líder es id_grupo).
CREATE INDEX IF NOT EXISTS ix_esquema_tipo
    ON esquema_evaluacion (id_tipo_evaluacion);


-- ---------------------------------------------------------------------
-- 3. AUDITORÍA Y TRAZABILIDAD EN BITÁCORA (RNF-05, BitacoraRepository)
-- ---------------------------------------------------------------------

-- Acelera los filtros de consulta de auditoría por usuario responsable y rango
-- cronológico en GET /api/bitacora?usuario=&desde=&hasta= (BitacoraRepository),
-- además de respaldar la llave foránea ON DELETE RESTRICT hacia usuario.
CREATE INDEX IF NOT EXISTS ix_bitacora_usuario
    ON bitacora (id_usuario, fecha_hora);

-- Optimiza la reconstrucción del historial de cambios sobre un registro puntual
-- de negocio (WHERE entidad = ? AND id_entidad = ?), útil para auditar la
-- trazabilidad completa de una inscripción, grupo o calificación.
CREATE INDEX IF NOT EXISTS ix_bitacora_entidad
    ON bitacora (entidad, id_entidad);
