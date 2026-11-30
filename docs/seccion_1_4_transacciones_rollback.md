# 1.4 Diseño transaccional, control de concurrencia y evidencia de rollback

Esta sección documenta cómo el módulo de inscripciones (Frente A) garantiza que una inscripción se registre completa o no se registre, que dos estudiantes no puedan ocupar el último cupo a la vez y que cada fallo deje la base de datos exactamente como estaba.

## 1.4.1 Arquitectura transaccional de extremo a extremo

El flujo de `POST /api/inscripciones` atraviesa tres capas, con una única transacción de base de datos:

```
Cliente HTTP
   │  POST /api/inscripciones {"idEstudiante": 7, "idGrupo": 16}
   ▼
InscripcionController.crear()            validar(): solo la forma (nulos) → 400
   │
   ▼
InscripcionRepository.inscribir()        @Transactional  ← se abre la transacción JDBC
   │  1) jdbc.update("CALL pr_inscribir_estudiante(?, ?)")
   │  2) buscarPorEstudianteYGrupo()     lee la fila en la MISMA transacción
   ▼
PostgreSQL: pr_inscribir_estudiante(p_id_estudiante, p_id_grupo)
```

1. **Controlador.** `InscripcionController.crear()` valida únicamente la forma de la solicitud (`idEstudiante` e `idGrupo` no nulos) y lanza `SolicitudInvalidaException` (HTTP 400) si falta alguno. No replica reglas de negocio: esas viven en la base de datos.
2. **Repositorio.** `InscripcionRepository.inscribir()` está anotado con `@Transactional`. Spring obtiene una conexión del pool, desactiva el autocommit y mantiene esa misma conexión para todas las sentencias del método. Dentro de ella ejecuta `CALL pr_inscribir_estudiante(?, ?)` y, a continuación, lee la inscripción con sus datos legibles (JOIN con `estudiante`, `usuario`, `grupo`, `asignatura` y `periodo`). Como el procedimiento no tiene parámetros `OUT`, la fila se localiza por `(id_estudiante, id_grupo)`, que es `UNIQUE`; esto sirve también para la reinscripción, donde se reactiva una fila `Retirado` y el `id_inscripcion` no cambia.
3. **Confirmación o reversión.** Si el método termina sin excepción, Spring ejecuta `COMMIT`: inscripción y bitácora se confirman juntas. Si el procedimiento o un trigger lanza una excepción, el driver la convierte en una `DataAccessException` (no verificada), Spring ejecuta `ROLLBACK` y la excepción sube hasta `ManejadorErrores`.

### Traducción de errores a HTTP

| Origen del error | SQLSTATE | Respuesta HTTP |
|---|---|---|
| `RAISE EXCEPTION` del procedimiento o de un trigger | `P0001` | `400` con el mensaje exacto de PostgreSQL en `{"error": "..."}` |
| Violación de integridad (UNIQUE, FK, CHECK, `ON DELETE RESTRICT`) | clase `23xxx` (`23505`, `23503`, `23514`, `23001`) | `409` |
| Cuerpo sin `idEstudiante` o `idGrupo` | (no llega a la base) | `400` |

El `DELETE /api/inscripciones/{id}` sobre una inscripción con calificaciones es un caso de la segunda fila: la FK de `calificacion` está declarada con `ON DELETE RESTRICT`, por lo que PostgreSQL responde `23001` (`restrict_violation`) y la API devuelve `409`.

### Por qué un solo límite transaccional

La inscripción involucra varias escrituras: la fila de `inscripcion` (insert o reactivación) y el registro `INSCRIPCION` en `bitacora`. Al ejecutarlas dentro de la misma transacción, ningún observador externo puede ver una inscripción sin su rastro de auditoría ni un rastro de auditoría sin inscripción. Además, la lectura posterior dentro de la misma transacción devuelve exactamente la fila que se acaba de escribir, sin depender del nivel de aislamiento ni de otras sesiones.

## 1.4.2 Control de concurrencia y prevención de sobrecupo e interbloqueos

### Problema

Sin control explícito, dos solicitudes simultáneas pueden leer el mismo conteo de inscritos (por ejemplo, 29 de 30), ambas concluir que queda un cupo y ambas insertar, dejando 31 inscritos. De igual forma, dos solicitudes del mismo estudiante hacia grupos con horarios que se cruzan pueden validar el traslape sobre una vista del mundo en la que la otra aún no existe.

### Bloqueo pesimista en `pr_inscribir_estudiante`

El procedimiento adquiere dos bloqueos de fila, siempre en este orden:

```sql
-- 1) El grupo: serializa todas las inscripciones que compiten por el mismo cupo
SELECT g.estado, g.cupo_maximo, g.fecha_inicio_inscripcion, g.fecha_fin_inscripcion, ...
FROM grupo g JOIN asignatura a ON a.id_asignatura = g.id_asignatura
WHERE g.id_grupo = p_id_grupo
FOR UPDATE OF g;

-- 2) El estudiante: serializa las inscripciones concurrentes del mismo estudiante
SELECT e.id_usuario, u.estado
FROM estudiante e JOIN usuario u ON u.id_usuario = e.id_usuario
WHERE e.id_estudiante = p_id_estudiante
FOR NO KEY UPDATE OF e;
```

- **`FOR UPDATE` sobre el grupo.** Quien llega segundo al mismo grupo espera a que la primera transacción termine (`COMMIT` o `ROLLBACK`). Cuando obtiene el bloqueo, cuenta los inscritos ya con la primera inscripción confirmada, de modo que el último cupo solo puede ser tomado una vez. El conteo y el `INSERT` ocurren dentro de la sección protegida, por lo que no hay ventana entre "verificar" y "escribir". El trigger `trg_insc_rn19_grupo_abierto` vuelve a ejecutar `SELECT ... FOR UPDATE` sobre la misma fila al escribir; como la transacción ya la retiene, no espera. Esto sirve de defensa en profundidad: cualquier otra ruta que inserte en `inscripcion` (sin pasar por el procedimiento) también serializa por grupo antes de que RN-21 cuente los inscritos, porque PostgreSQL ejecuta los triggers `BEFORE` de una misma tabla en orden alfabético y RN-19 corre primero.
- **`FOR NO KEY UPDATE` sobre el estudiante.** Protege la validación de traslapes (RN-22): dos inscripciones del mismo estudiante en grupos distintos se serializan, así que la segunda ve el horario de la primera. Se usa `NO KEY UPDATE` y no `UPDATE` porque es el bloqueo más débil que basta: no entra en conflicto con `FOR KEY SHARE`, que las claves foráneas que referencian a `estudiante` (por ejemplo, el `INSERT` de una inscripción) adquieren sobre la fila padre. Así el procedimiento no se bloquea a sí mismo ni a otras escrituras legítimas.

### Orden determinista y ausencia de interbloqueos

Un interbloqueo exige un ciclo de espera: la transacción A retiene R1 y espera R2, mientras B retiene R2 y espera R1. Como todas las ejecuciones del procedimiento adquieren los recursos en el mismo orden global (**primero grupo, después estudiante**), no puede formarse ese ciclo entre dos inscripciones:

| Caso | Comportamiento |
|---|---|
| Dos estudiantes, mismo grupo | Se serializan en el bloqueo del grupo; la segunda espera. |
| Mismo estudiante, grupos distintos | Cada una bloquea su grupo y compite por el estudiante; la segunda espera la primera, sin ciclo. |
| Estudiantes y grupos distintos | No comparten recursos; se ejecutan en paralelo. |

Si el orden fuese libre (una transacción bloquea estudiante→grupo y otra grupo→estudiante), sí podría formarse el ciclo. El orden fijo elimina esa posibilidad. Este razonamiento cubre las transacciones que usan el procedimiento; cualquier otro código que bloquee estas mismas filas debe respetar el mismo orden.

### Validación y auditoría dentro de la transacción protegida

Con ambos bloqueos retenidos, las reglas se verifican en dos capas sobre un estado estable. El procedimiento las comprueba en su cuerpo, antes de escribir, para dar mensajes claros; los triggers `BEFORE INSERT OR UPDATE OF estado` sobre `inscripcion` vuelven a comprobarlas en el momento de la escritura, de modo que la integridad no depende de que todas las rutas usen el procedimiento:

| Regla | Qué verifica | En el procedimiento | En trigger |
|---|---|---|---|
| (cuenta) | La cuenta del estudiante está `Activo`. | Paso 2 | (no) |
| RN-19 | El grupo está en estado `Abierto`. | Paso 3 | `trg_insc_rn19_grupo_abierto` |
| RN-20 | La fecha actual está dentro de la ventana de inscripción. | Paso 3 | `trg_insc_rn20_fecha` |
| RN-17 | El estudiante no está ya `Inscrito` en el grupo (un `Retirado` se reactiva). | Paso 4 | UNIQUE `(id_estudiante, id_grupo)` |
| RN-21 | Los inscritos no superan el `cupo_maximo`. | Paso 5 | `trg_insc_rn21_cupo` |
| RN-22 | Sin traslape con otro grupo `Inscrito` del mismo periodo. | (no) | `trg_insc_rn22_traslape` |

El traslape (RN-22) solo lo valida el trigger, así que se detecta en el paso 6, al ejecutar el `INSERT` o el `UPDATE` de la inscripción; las demás reglas se detectan antes, en los pasos 2 a 5. Los triggers se disparan únicamente cuando la inscripción pasa a `Inscrito` o `EnEspera`: un retiro (`UPDATE ... estado = 'Retirado'`) no los activa.

Cualquier incumplimiento lanza `RAISE EXCEPTION` (`P0001`) y aborta la transacción completa. Solo si todas las validaciones pasan se escribe la inscripción y, en la misma transacción, el registro `INSCRIPCION` en `bitacora` (`entidad = 'inscripcion'`, `id_entidad` = `id_inscripcion`), tomando el `id_usuario` del estudiante. La bitácora es inmutable (un trigger rechaza `DELETE`), por lo que la única forma de que un intento fallido no deje rastro es que su escritura nunca se confirme, que es exactamente lo que garantiza el rollback.

## 1.4.3 Evidencia de rollback: guion Antes / Fallo / Después

**Objetivo:** demostrar que un intento de inscripción rechazado no modifica `inscripcion` ni `bitacora`, y que los cupos publicados en `vw_cupos_grupo` no cambian.

**Preparación:** base cargada con los scripts `01` a `05`, API en `http://localhost:8080` y una sesión `psql` (o pgAdmin) abierta sobre la base.

### Escenario A: sobrecupo en `g15` (RN-21)

`g15` tiene cupo 3, ya lleno con los estudiantes 2, 3 y 4 (y el estudiante 20 en `EnEspera`). El estudiante 7 no tiene inscripción en ese grupo.

#### A.1 Antes

```sql
-- Inscripciones de g15 y del estudiante 7 en g15
SELECT id_inscripcion, id_estudiante, id_grupo, estado
FROM inscripcion
WHERE id_grupo = 15
ORDER BY id_inscripcion;

SELECT COUNT(*) AS filas_est7_g15
FROM inscripcion WHERE id_estudiante = 7 AND id_grupo = 15;

-- Cupos publicados
SELECT id_grupo, cupo_maximo, inscritos, en_espera, cupos_disponibles
FROM vw_cupos_grupo WHERE id_grupo = 15;

-- Estado de la bitácora (conteo y último id)
SELECT COUNT(*) AS total_bitacora, MAX(id_bitacora) AS ultimo_id FROM bitacora;
```

Resultado esperado: tres filas `Inscrito` y una `EnEspera` en `g15`; `filas_est7_g15 = 0`; `inscritos = 3`, `cupos_disponibles = 0`. Anotar `total_bitacora` y `ultimo_id`.

#### A.2 Fallo controlado

```bash
curl -i -X POST http://localhost:8080/api/inscripciones \
  -H "Content-Type: application/json" \
  -d '{"idEstudiante": 7, "idGrupo": 15}'
```

Resultado esperado: `HTTP/1.1 400` y un cuerpo `{"error": "..."}` con el mensaje exacto del `RAISE EXCEPTION`, del estilo `El grupo 15 (<asignatura>) no tiene cupo disponible: cupo máximo 3, inscritos 3`. Dentro de la base ocurre lo siguiente: Spring abre la transacción, el procedimiento bloquea el grupo y el estudiante, la validación de cupo del paso 5 falla antes de cualquier escritura, PostgreSQL aborta la transacción y Spring ejecuta `ROLLBACK`, que libera los bloqueos.

#### A.3 Después

Repetir exactamente las consultas de A.1.

Resultado esperado, idéntico al de A.1:

| Verificación | Antes | Después |
|---|---|---|
| Filas de `inscripcion` en `g15` | 4 | 4 |
| `filas_est7_g15` | 0 | 0 |
| `inscritos` / `cupos_disponibles` en `vw_cupos_grupo` | 3 / 0 | 3 / 0 |
| `total_bitacora` | N | N |
| `ultimo_id` de `bitacora` | M | M |

No existe inscripción huérfana del estudiante 7 ni entrada de auditoría del intento. La comparación debe hacerse con `COUNT(*)` y `MAX(id_bitacora)`, no con el valor de la secuencia: las secuencias de PostgreSQL no son transaccionales y pueden haber avanzado, lo cual es normal y no afecta a los datos.

### Escenario B: traslape de horario en `g17` (RN-22)

Un estudiante activo inscrito en `g10` (Lun/Mié 07:00-09:00) no puede inscribirse en `g17` (Lun 07:00-09:00 y Jue 14:00-16:00).

#### B.1 Antes

```sql
-- Elegir un estudiante activo inscrito en g10 y sin fila en g17
SELECT i.id_estudiante
FROM inscripcion i
JOIN estudiante e ON e.id_estudiante = i.id_estudiante
JOIN usuario u ON u.id_usuario = e.id_usuario
WHERE i.id_grupo = 10 AND i.estado = 'Inscrito' AND u.estado = 'Activo'
  AND NOT EXISTS (SELECT 1 FROM inscripcion x
                  WHERE x.id_estudiante = i.id_estudiante AND x.id_grupo = 17)
ORDER BY i.id_estudiante LIMIT 1;
-- Supongamos que devuelve el estudiante :E

SELECT COUNT(*) AS filas_est_g17 FROM inscripcion WHERE id_estudiante = :E AND id_grupo = 17;
SELECT inscritos, cupos_disponibles FROM vw_cupos_grupo WHERE id_grupo = 17;
SELECT dia, hora_inicio, hora_fin, asignatura_codigo, numero
FROM vw_horario_estudiante WHERE id_estudiante = :E AND periodo_codigo = '2026-3'
ORDER BY dia_semana, hora_inicio;
SELECT COUNT(*) AS total_bitacora, MAX(id_bitacora) AS ultimo_id FROM bitacora;
```

Resultado esperado: `filas_est_g17 = 0`, `g17` vacío (`inscritos = 0`), el horario del estudiante muestra los bloques de `g10` y anotar `total_bitacora` y `ultimo_id`.

#### B.2 Fallo controlado

```bash
curl -i -X POST http://localhost:8080/api/inscripciones \
  -H "Content-Type: application/json" \
  -d '{"idEstudiante": <E>, "idGrupo": 17}'
```

Resultado esperado: `HTTP/1.1 400` con el mensaje del trigger RN-22, del estilo `Conflicto de horario: el estudiante <E> ya está inscrito en el grupo 10 (<asignatura>) el día 1 de 07:00:00 a 09:00:00`. En este caso `g17` está `Abierto`, con ventana vigente y cupo disponible, así que el procedimiento supera los pasos 1 a 5 (con el grupo y el estudiante ya bloqueados) y la solicitud solo puede rechazarla RN-22. Es un fallo a mitad de ejecución: ocurre en el paso 6, al escribir la inscripción, y el paso 7 (auditoría en `bitacora`) nunca llega a ejecutarse. Como el trigger es `BEFORE`, la fila no llega a almacenarse; el `ROLLBACK` de Spring cierra la transacción y libera los bloqueos.

#### B.3 Después

Repetir las consultas de B.1.

Resultado esperado: `filas_est_g17 = 0`, `inscritos = 0` en `g17`, el horario del estudiante idéntico (sin bloques de `g17`) y `total_bitacora` / `ultimo_id` sin cambios.

### Escenario C: atomicidad de inscripción y bitácora (rollback forzado)

En el escenario A el rechazo ocurre antes de escribir y en el B durante la escritura, pero en ninguno llega a existir una inscripción confirmada. Este tercer escenario demuestra el caso restante: cuando una inscripción válida ya se escribió (pasos 6 y 7 completos), si la transacción no se confirma desaparecen **a la vez** la fila de `inscripcion` y la entrada de `bitacora`. Se ejecuta en `psql` con una transacción explícita:

```sql
-- Antes
SELECT COUNT(*) AS insc FROM inscripcion;
SELECT COUNT(*) AS bit, MAX(id_bitacora) AS ultimo_id FROM bitacora;

BEGIN;
CALL pr_inscribir_estudiante(7, 16);

-- Dentro de la transacción: ambas escrituras son visibles
SELECT id_inscripcion, estado FROM inscripcion WHERE id_estudiante = 7 AND id_grupo = 16;
SELECT id_bitacora, accion, entidad, id_entidad
FROM bitacora ORDER BY id_bitacora DESC LIMIT 1;

ROLLBACK;

-- Después: ninguna de las dos existe
SELECT COUNT(*) AS insc FROM inscripcion;
SELECT COUNT(*) AS bit, MAX(id_bitacora) AS ultimo_id FROM bitacora;
SELECT COUNT(*) AS filas_est7_g16 FROM inscripcion WHERE id_estudiante = 7 AND id_grupo = 16;
```

Resultado esperado: dentro de la transacción aparecen la inscripción `Inscrito` y la fila `INSCRIPCION` de bitácora; tras el `ROLLBACK` los conteos y `MAX(id_bitacora)` vuelven a los valores iniciales y `filas_est7_g16 = 0`. Este es el mismo mecanismo que automatiza `sql/06_pruebas.sql` con el rollback controlado (`P9999`).

### Evidencia automatizada

`sql/06_pruebas.sql` reproduce estos escenarios y comprueba mediante `ASSERT` el estado posterior:

| Prueba | Qué demuestra |
|---|---|
| 1 | Éxito y auditoría en `bitacora`, revertido al final con rollback controlado. |
| 2 | Sobrecupo en `g15` (RN-21): conteo de `Inscrito` sigue en 3 y sin bitácora nueva. |
| 3 | Traslape `g10`/`g17` (RN-22): sin fila en `g17` ni bitácora nueva. |
| 4 | Grupo `EnCurso` (RN-19) rechazado sin efectos. |
| 5 | Ventana cerrada (RN-20) rechazada y fechas de `g16` restauradas. |
| 6 | Retiro, desaparición del horario y reinscripción con el mismo `id_inscripcion`. |
| 7 | `ON DELETE RESTRICT`: la inscripción `1`, con notas, no puede borrarse (`23001`). |

La salida esperada son siete líneas `[PRUEBA n] PASO`, la línea `[CIERRE] PASO` (la base semilla quedó intacta) y una tabla resumen con siete filas `PASO`.

## 1.4.4 Conclusión

- Una inscripción es una unidad atómica: `inscripcion` y `bitacora` se confirman o se revierten juntas, porque `@Transactional` mantiene una única transacción JDBC desde la llamada al procedimiento hasta la lectura de la fila creada.
- El sobrecupo se evita en la base de datos, no en la aplicación: el bloqueo `FOR UPDATE` del grupo serializa a quienes compiten por el mismo cupo, y el bloqueo `FOR NO KEY UPDATE` del estudiante serializa la validación de traslapes.
- El orden fijo de adquisición (grupo y luego estudiante) impide los ciclos de espera entre inscripciones concurrentes.
- Cualquier regla incumplida (RN-19 a RN-22, cuenta inactiva) aborta la transacción completa, la API responde `400` con el mensaje exacto de la base y las consultas posteriores confirman que no queda ningún rastro del intento.
