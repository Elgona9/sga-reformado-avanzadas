<div align="center">

<img src="docs\banner_sga.svg" alt="SGA Reformado" width="100%" />

<h1>SGA Reformado</h1>

<h3>Sistema de Gestión Académica con reglas de negocio aplicadas dentro de PostgreSQL</h3>

<p>
  <strong>Universidad Distrital Francisco José de Caldas</strong> · Ingeniería de Sistemas<br/>
  Bases de Datos Avanzadas · Docente: René Alejandro Lobo Quintero · 2026-3
</p>

<p>
  <a href="#descripción-del-sistema">Descripción</a> ·
  <a href="#requerimientos-funcionales">Funcionalidades</a> ·
  <a href="#arquitectura">Arquitectura</a> ·
  <a href="#diagrama-er">Diagrama ER</a> ·
  <a href="#instalación-y-configuración">Instalación</a> ·
  <a href="#endpoints-principales">Endpoints</a> ·
  <a href="#integrantes-del-grupo">Integrantes</a>
</p>

</div>

---

<div align="center">

| 🗄️ Tablas | ⚡ Triggers | ⚙️ Rutinas SQL | 👁️ Vistas | 🚀 Índices | 🌐 Endpoints |
| :---: | :---: | :---: | :---: | :---: | :---: |
| **18** | **21** | **5** | **4** | **7** | **26** |

</div>

---

## Descripción del sistema

La comunidad académica de la Universidad Distrital (estudiantes, docentes, decanos y personal administrativo) gestiona inscripciones, horarios y notas en el sistema Cóndor, que presenta cuellos de botella de rendimiento y concurrencia durante los periodos de inscripción masiva. **SGA Reformado** rediseña ese modelo de datos en **PostgreSQL** y lo expone mediante una **API REST en Spring Boot** (con `JdbcTemplate`, SQL escrito a mano y sin ORM) acompañada de una **interfaz web** servida por la misma API.

> [!IMPORTANT]
> **La base de datos se defiende sola:** cupos máximos, traslapes de horario (estudiante, docente y espacio físico), ventanas de inscripción, integridad de roles y auditoría inmutable se garantizan con restricciones, procedimientos almacenados y triggers en PostgreSQL. Ninguna operación —venga desde la API o desde pgAdmin— puede dejar datos inconsistentes.

| Rol | Responsabilidades dentro del sistema |
| :--- | :--- |
| **Estudiante** | Se inscribe y retira de grupos, consulta su horario personal y revisa sus calificaciones |
| **Docente** | Consulta sus grupos, registra, modifica y elimina calificaciones con auditoría automática |
| **Decano** | Crea grupos con sus horarios y supervisa la oferta académica y el rendimiento de su facultad |
| **Administrador** | Gestiona catálogos (asignaturas, estudiantes, docentes) y audita la bitácora del sistema |

---

## Requerimientos funcionales

| # | Funcionalidad | Mecanismo en PostgreSQL / API |
| :---: | :--- | :--- |
| **1** | Inscribirse en un grupo con cupo disponible | Procedimiento `pr_inscribir_estudiante` en una sola transacción (`POST /api/inscripciones`) |
| **2** | Retirar una inscripción y reinscribirse | Cambio de estado a `Retirado` (`PUT /api/inscripciones/{id}/retirar`) y borrado controlado |
| **3** | Consultar el horario personal del estudiante | Vista `vw_horario_estudiante` (`GET /api/estudiantes/{idEstudiante}/horario`) |
| **4** | Crear un grupo con sus horarios (todo o nada) | Procedimiento `pr_crear_grupo` (`POST /api/grupos`) |
| **5** | Registrar, modificar y eliminar calificaciones con auditoría | CRUD `/api/calificaciones` + `set_config('app.id_usuario', ...)` + trigger `AFTER` en `bitacora` |
| **6** | Calcular la nota definitiva ponderada por inscripción | Vista `vw_definitiva_inscripcion` + `esquema_evaluacion` |
| **7** | Reporte de rendimiento por asignatura y periodo | Función almacenada `fn_reporte_rendimiento_asignatura` |
| **8** | Iniciar sesión y registrar el último acceso | Función `fn_autenticar_usuario` con `bcrypt` (`POST /api/auth/login`) |
| **9** | Grupos con más inscritos que el promedio de su periodo | Subconsulta correlacionada (`GET /api/grupos/mas-inscritos-que-el-promedio`) |
| **10** | Consultar la bitácora de auditoría con filtros | Consulta dinámica sobre `bitacora` (`GET /api/bitacora`), protegida por trigger inmutable |
| **11** | CRUD completo de catálogos y entidades principales | Endpoints REST con códigos `200`, `201`, `204`, `400`, `404` y `409` |

---

## Arquitectura

```mermaid
flowchart LR
    UI["🖥️ Interfaz web<br/>HTML5 + CSS3 + JS (fetch)"] -->|"HTTP + JSON"| API["☕ API REST<br/>Spring Boot + JdbcTemplate"]
    API -->|"CALL / SELECT<br/>(@Transactional)"| DB[("🐘 PostgreSQL 16")]
    subgraph DB_LOGIC ["Lógica dentro de la base de datos"]
        direction TB
        P["⚙️ 5 Procedimientos y funciones"]
        T["⚡ 21 Triggers BEFORE / AFTER"]
        V["👁️ 4 Vistas · 🚀 7 Índices"]
    end
    DB --- DB_LOGIC

    style UI fill:#FFF9F1,stroke:#80021A,stroke-width:2px,color:#2D1A1E
    style API fill:#F3E8D6,stroke:#80021A,stroke-width:2px,color:#2D1A1E
    style DB fill:#80021A,stroke:#42010D,stroke-width:2px,color:#FFF9F1
    style DB_LOGIC fill:#FFF9F1,stroke:#D64F60,stroke-width:2px,color:#2D1A1E
```

- **Interfaz web** (`api/src/main/resources/static/`): consume únicamente la API REST mediante `fetch` y muestra los mensajes de error devueltos por el servidor; nunca se conecta directamente a PostgreSQL.
- **API REST** (`co.edu.udistrital.sga`): utiliza `JdbcTemplate` con SQL explícito y un manejador global (`ManejadorErrores`) que traduce `RAISE EXCEPTION` (`SQLState P0001`) a `400 Bad Request` y violaciones de restricción (`SQLState 23xxx`) a `409 Conflict`.
- **PostgreSQL**: concentra las reglas de negocio, el control de concurrencia y la auditoría.

---

## Diagrama ER

El modelo está compuesto por **18 tablas** con llaves primarias (`PK`), llaves foráneas (`FK`) y restricciones de integridad que coinciden exactamente con `sql/01_create.sql`.

<div align="center">
  <img src="docs/er-completo.png" alt="Diagrama ER completo del SGA Reformado (18 tablas)" width="100%" />
  <br/>

  <em>Diagrama Entidad-Relación completo (18 tablas) generado directamente desde el catálogo de PostgreSQL.</em>
</div>

<br/>

### Vistas detalladas por módulo

<table>
  <tr>
    <td align="center" width="50%">
      <strong>Usuarios, perfiles y estructura institucional</strong><br/><br/>
      <a href="docs/er-detalle-usuarios.png">
        <img src="docs/er-detalle-usuarios.png" alt="Detalle ER: usuarios, perfiles y estructura institucional" width="100%" />
      </a>
    </td>
    <td align="center" width="50%">
      <strong>Grupos, horarios, inscripciones y calificaciones</strong><br/><br/>
      <a href="docs/er-detalle-grupos.png">
        <img src="docs/er-detalle-grupos.png" alt="Detalle ER: grupos, inscripciones y calificaciones" width="100%" />
      </a>
    </td>
  </tr>
</table>

| Área funcional | Tablas incluidas |
| :--- | :--- |
| **Usuarios y perfiles** | `rol`, `usuario`, `estudiante`, `docente`, `decano` |
| **Estructura institucional** | `facultad`, `programa`, `departamento`, `asignatura`, `periodo`, `espacio_fisico` |
| **Oferta académica** | `grupo`, `horario_grupo`, `esquema_evaluacion` |
| **Inscripción y notas** | `inscripcion`, `tipo_evaluacion`, `calificacion` |
| **Auditoría** | `bitacora` |

> [!NOTE]
> **Decisiones de seguridad y modelado:**
> - El documento de identidad se guarda **cifrado** (`pgp_sym_encrypt`) y como **HMAC-SHA256** para garantizar unicidad sin exponer el número en texto plano; las contraseñas usan **bcrypt** (`pgcrypto`).
> - `inscripcion` resuelve la relación N:M entre `estudiante` y `grupo` manteniendo su propio estado (`Inscrito`, `Retirado`, `EnEspera`).
> - La nota definitiva se pondera según `esquema_evaluacion` propio de cada grupo (los porcentajes deben sumar `100`).

---

## Lógica en la base de datos

Todos los scripts SQL en `sql/` incluyen comentarios en español explicando propósito, momento de ejecución y comportamiento de cada bloque.

### Procedimientos y funciones (`sql/03_procedimientos_triggers.sql`)

| Objeto | Tipo | Qué hace |
| :--- | :---: | :--- |
| `pr_inscribir_estudiante(p_id_estudiante, p_id_grupo)` | Procedimiento | Valida estado, fechas, duplicados, cupo y traslapes; bloquea filas con `FOR UPDATE` para evitar sobrecupo |
| `pr_crear_grupo(...)` | Procedimiento | Crea el grupo y sus horarios en una sola transacción; si algún horario choca, revierte todo |
| `pr_definir_esquema_evaluacion(p_id_docente, p_id_grupo, p_esquema)` | Procedimiento | Define los porcentajes de evaluación del grupo verificando que sumen 100 |
| `fn_autenticar_usuario(p_nombre_usuario, p_contrasena)` | Función | Valida credenciales con `crypt`, exige estado `Activo` y actualiza `ultimo_acceso` |
| `fn_reporte_rendimiento_asignatura(p_id_docente, p_id_asignatura, p_id_periodo)` | Función | Devuelve estudiantes, promedio, aprobados, reprobados y tasa de aprobación por periodo |

<details>
<summary><strong>Ver los triggers principales (21 en total en <code>sql/03_procedimientos_triggers.sql</code>)</strong></summary>

<br/>

| Momento | Trigger | Regla que protege |
| :---: | :--- | :--- |
| `BEFORE` | `trg_estudiante_rn06_rol`, `trg_docente_rn07_rol` | Exigen que el usuario asociado tenga rol `Estudiante` o `Docente` |
| `BEFORE` | `trg_insc_rn21_cupo` | Impide superar `cupo_maximo` del grupo |
| `BEFORE` | `trg_insc_rn22_traslape` | Impide que un estudiante inscriba dos grupos con horarios cruzados |
| `BEFORE` | `trg_insc_rn19_grupo_abierto`, `trg_insc_rn20_fecha` | Solo permite inscribir en grupos `Abierto` y dentro de la ventana de fechas |
| `BEFORE` | `trg_horario_rn15_docente`, `trg_horario_rn16_espacio` | Evita traslapes de horario del mismo docente o del mismo espacio físico |
| `BEFORE` | `trg_calificacion_rn24_inscrito`, `trg_calificacion_rn31_esquema` | Solo permite calificar inscripciones activas y tipos presentes en el esquema |
| `AFTER` | `trg_calificacion_rn26_auditoria` | Registra en `bitacora` toda creación, modificación o eliminación de notas |
| `AFTER` | `trg_grupo_auditoria_estado` | Registra en `bitacora` cada cambio de estado de un grupo |
| `BEFORE` | `trg_bitacora_rn27_inmutable` | Impide `UPDATE`, `DELETE` o `TRUNCATE` sobre `bitacora` |

</details>

### Vistas (`sql/04_vistas.sql`) e Índices (`sql/05_indices.sql`)

| Recurso | Nombres y propósito |
| :--- | :--- |
| **4 Vistas** | `vw_definitiva_inscripcion` (nota definitiva ponderada), `vw_cupos_grupo` (ocupación y vigencia por grupo), `vw_horario_grupo` (horario completo por grupo), `vw_horario_estudiante` (horario personal del estudiante) |
| **7 Índices** | `ix_inscripcion_grupo` (conteo de cupos), `ix_grupo_docente_periodo` y `ix_grupo_espacio_periodo` (traslapes), `ix_estudiante_programa` y `ix_esquema_tipo` (joins frecuentes), `ix_bitacora_usuario` e `ix_bitacora_entidad` (filtros de auditoría) |

---

## Instalación y configuración

### Requisitos previos

| Herramienta | Versión recomendada |
| :--- | :--- |
| **JDK** | 17 o superior |
| **PostgreSQL** | 14 o superior (probado en 16) con extensión `pgcrypto` |
| **Git** | Cualquier versión reciente |

### 1. Clonar el repositorio

```bash
git clone https://github.com/Elgona9/sga-reformado-avanzadas.git
cd sga-reformado-avanzadas
```

### 2. Crear la base de datos y ejecutar los scripts en orden

Sobre una base de datos vacía, ejecuta los scripts en este orden exacto (también puedes correrlos desde **pgAdmin · Query Tool**):

```bash
createdb sga
psql -d sga -v ON_ERROR_STOP=1 -f sql/01_create.sql
psql -d sga -v ON_ERROR_STOP=1 -f sql/02_datos.sql
psql -d sga -v ON_ERROR_STOP=1 -f sql/03_procedimientos_triggers.sql
psql -d sga -v ON_ERROR_STOP=1 -f sql/04_vistas.sql
psql -d sga -v ON_ERROR_STOP=1 -f sql/05_indices.sql
```

| Orden | Script | Contenido |
| :---: | :--- | :--- |
| 1 | `sql/01_create.sql` | 18 tablas, llaves primarias, llaves foráneas y restricciones (`CHECK`, `NOT NULL`, `UNIQUE`) |
| 2 | `sql/02_datos.sql` | Datos de prueba: 40 usuarios, 17 grupos, 244 inscripciones y 784 calificaciones |
| 3 | `sql/03_procedimientos_triggers.sql` | Procedimientos almacenados, funciones y 21 triggers |
| 4 | `sql/04_vistas.sql` | Las 4 vistas del sistema |
| 5 | `sql/05_indices.sql` | Los 7 índices justificados en comentarios |
| *(Opcional)* | `sql/06_pruebas.sql` | Pruebas automatizadas de restricciones, casos de uso, triggers y rollback |

> [!TIP]
> Los grupos **14 a 17** se cargan con fechas de inscripción relativas a `CURRENT_DATE`, así que puedes probar inscripciones en vivo el mismo día que ejecutes `02_datos.sql`.

### 3. Configurar la conexión a PostgreSQL

Copia el archivo de ejemplo y agrega tus credenciales locales (`application.properties` está en `.gitignore` y nunca se sube):

**Windows (PowerShell):**
```powershell
Copy-Item api/src/main/resources/application.example.properties api/src/main/resources/application.properties
```

**Linux / macOS:**
```bash
cp api/src/main/resources/application.example.properties api/src/main/resources/application.properties
```

Edita `api/src/main/resources/application.properties`:

```properties
spring.datasource.url=jdbc:postgresql://localhost:5432/sga
spring.datasource.username=postgres
spring.datasource.password=TU_CONTRASEÑA
server.port=8080
```

### 4. Arrancar la API y abrir la interfaz web

**Windows (PowerShell):**
```powershell
cd api
.\mvnw.cmd spring-boot:run
```

**Linux / macOS:**
```bash
cd api
./mvnw spring-boot:run
```

Cuando aparezca `Tomcat started on port 8080`, abre **`http://localhost:8080`** en tu navegador. La API REST y la interfaz web se sirven desde el mismo servidor.

### Usuarios de prueba

Todos los usuarios precargados comparten la contraseña **`Sga2026*`**:

| Usuario | Contraseña | Rol |
| :--- | :--- | :--- |
| `mcardenas` | `Sga2026*` | Administrador General |
| `acuervo` | `Sga2026*` | Decano de Ingeniería |
| `gsandoval` | `Sga2026*` | Docente |
| `cmontoya` | `Sga2026*` | Estudiante |

---

## Endpoints principales

**Convención de respuestas HTTP:** `200` consulta/actualización · `201` creación · `204` eliminación · `400` validación o `RAISE EXCEPTION` (`P0001`) · `404` no existe · `409` violación de restricción (`UNIQUE`, `FK`, `CHECK`, `23xxx`). Todos los errores responden con `{"error": "mensaje"}`.

### Salud y Autenticación

| Método | Endpoint | Descripción |
| :---: | :--- | :--- |
| `GET` | `/api/salud` | Verifica que la API está activa y conectada a PostgreSQL |
| `POST` | `/api/auth/login` | Autentica usuario y actualiza último acceso (`fn_autenticar_usuario`) |

### Catálogos (Asignaturas, Estudiantes y Docentes)

| Método | Endpoint | Descripción |
| :---: | :--- | :--- |
| `GET` <br/> `POST` | `/api/asignaturas` | Lista o crea asignaturas (`200` / `201`) |
| `GET` <br/> `PUT` <br/> `DELETE` | `/api/asignaturas/{id}` | Consulta, actualiza o elimina una asignatura (`409` si tiene grupos) |
| `GET` <br/> `POST` | `/api/estudiantes` | Lista o crea estudiantes (transaccional `usuario` + `estudiante`) |
| `GET` <br/> `PUT` <br/> `DELETE` | `/api/estudiantes/{id}` | Consulta, actualiza o elimina un estudiante |
| `GET` | `/api/estudiantes/{idEstudiante}/horario` | Horario personal del estudiante (vista `vw_horario_estudiante`) |
| `GET` <br/> `POST` | `/api/docentes` | Lista o crea docentes (transaccional `usuario` + `docente`) |
| `GET` <br/> `PUT` <br/> `DELETE` | `/api/docentes/{id}` | Consulta, actualiza o elimina un docente |

### Grupos, Inscripciones, Calificaciones y Auditoría

| Método | Endpoint | Descripción |
| :---: | :--- | :--- |
| `GET` | `/api/grupos` | Lista grupos con cupos (`vw_cupos_grupo`); filtros `?idPeriodo=&idAsignatura=` |
| `GET` | `/api/grupos/{id}` | Detalle de un grupo con sus horarios |
| `POST` | `/api/grupos` | Crea un grupo con horarios mediante `pr_crear_grupo` (`201`) |
| `PUT` | `/api/grupos/{id}` | Actualiza grupo y horarios; cabecera opcional `X-Usuario-Id` para auditoría |
| `DELETE` | `/api/grupos/{id}` | Elimina un grupo (`204`, o `409` si tiene inscripciones) |
| `GET` | `/api/grupos/mas-inscritos-que-el-promedio` | **Subconsulta correlacionada (R5)**; filtro opcional `?idPeriodo=` |
| `GET` <br/> `POST` | `/api/inscripciones` | Lista inscripciones o ejecuta **`pr_inscribir_estudiante` (caso principal R8)** |
| `GET` <br/> `DELETE` | `/api/inscripciones/{id}` | Consulta o elimina una inscripción |
| `PUT` | `/api/inscripciones/{id}/retirar` | Retira una inscripción activa |
| `GET` <br/> `POST` | `/api/calificaciones` | Lista o registra calificaciones (fija `app.id_usuario` para auditoría R4) |
| `GET` <br/> `PUT` <br/> `DELETE` | `/api/calificaciones/{id}` | Consulta, modifica o elimina una calificación con auditoría en `bitacora` |
| `GET` | `/api/bitacora` | Consulta la bitácora con filtros `?usuario=&accion=&desde=&hasta=` |

---

## Caso de uso principal: inscripción

`POST /api/inscripciones` ejecuta `CALL pr_inscribir_estudiante(?, ?)` dentro de una única transacción (`@Transactional`). La evidencia detallada de diseño transaccional y pruebas de rollback se encuentra en [docs/seccion\_1\_4\_transacciones\_rollback.md](docs/seccion_1_4_transacciones_rollback.md).

```mermaid
sequenceDiagram
    actor Est as Estudiante (UI / Postman)
    participant API as Spring Boot (@Transactional)
    participant DB as PostgreSQL (pr_inscribir_estudiante)

    Est->>API: POST /api/inscripciones {"idEstudiante": 10, "idGrupo": 15}
    API->>DB: BEGIN + CALL pr_inscribir_estudiante(10, 15)
    DB->>DB: SELECT ... FROM grupo FOR UPDATE (evita sobrecupo)
    DB->>DB: Valida estado, fechas, cupo y traslapes (triggers BEFORE)
    alt Cupo disponible y sin traslapes
        DB-->>API: COMMIT (inscripción registrada)
        API-->>Est: 201 Created + JSON inscripción
    else Error de negocio (ej. sin cupo o traslape)
        DB-->>API: ROLLBACK + RAISE EXCEPTION (SQLState P0001)
        API-->>Est: 400 Bad Request + {"error": "El grupo 15 no tiene cupo..."}
    end
```

**Ejemplo de solicitud:**
```json
{ "idEstudiante": 10, "idGrupo": 16 }
```

**Ejemplo de rechazo por regla de negocio (`400 Bad Request`):**
```json
{ "error": "El grupo 15 (Redes de Computadores) no tiene cupo disponible: cupo máximo 3, inscritos 3" }
```

---

## Estructura del repositorio

<details>
<summary><strong>Ver árbol de archivos del proyecto</strong></summary>

```text
.
├── README.md
├── sql/
│   ├── 01_create.sql
│   ├── 02_datos.sql
│   ├── 03_procedimientos_triggers.sql
│   ├── 04_vistas.sql
│   ├── 05_indices.sql
│   └── 06_pruebas.sql
├── api/                                # Spring Boot + JdbcTemplate (Maven)
│   └── src/main/
│       ├── java/co/edu/udistrital/sga/ # controller, repository, model, exception
│       └── resources/
│           ├── application.example.properties
│           └── static/                 # interfaz web (index.html, styles.css, app.js)
└── docs/
    ├── banner-sga.svg
    ├── er-completo.png
    ├── er-detalle-grupos.png
    ├── er-detalle-usuarios.png
    └── seccion_1_4_transacciones_rollback.md
```

</details>

---

## Integrantes del grupo

| Integrante | Código | Rol | Frente de trabajo |
| :--- | :---: | :---: | :--- |
| **Anderson David Arenas Gutiérrez** | `20231020030` | Desarrollo | **A** · Inscripciones (caso principal), índices, vista de horario, pruebas y rollback |
| **Andrés Felipe Ruiz Vasallo** | `20231020146` | Desarrollo | **B** · Grupos (`pr_crear_grupo`), calificaciones con auditoría, vistas y diagrama ER |
| **David Zahid Riveros Hernández** | `20231020017` | Desarrollo | **C** · Proyecto base, catálogos (asignatura, estudiante, docente), login, subconsulta, bitácora, interfaz base y README |

---

<div align="center">
  <sub>Universidad Distrital Francisco José de Caldas · Ingeniería de Sistemas · Bases de Datos Avanzadas · Grupo 82 · 2026</sub>
</div>