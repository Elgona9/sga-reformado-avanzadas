-- ---------------------------------------------------------------------
-- Índices sobre llaves foráneas y columnas de consulta frecuente
-- ---------------------------------------------------------------------
CREATE INDEX ix_estudiante_programa   ON estudiante (id_programa);
CREATE INDEX ix_grupo_docente_periodo ON grupo (id_docente, id_periodo);
CREATE INDEX ix_grupo_espacio_periodo ON grupo (id_espacio, id_periodo);
CREATE INDEX ix_grupo_asignatura      ON grupo (id_asignatura);
CREATE INDEX ix_horario_grupo         ON horario_grupo (id_grupo);
CREATE INDEX ix_inscripcion_grupo     ON inscripcion (id_grupo, estado);
CREATE INDEX ix_calificacion_insc     ON calificacion (id_inscripcion);
CREATE INDEX ix_esquema_tipo          ON esquema_evaluacion (id_tipo_evaluacion);
CREATE INDEX ix_bitacora_usuario      ON bitacora (id_usuario, fecha_hora);
CREATE INDEX ix_bitacora_entidad      ON bitacora (entidad, id_entidad);