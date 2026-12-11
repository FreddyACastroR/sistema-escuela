# Contratos de comunicación

Formatos exactos de lo que viaja entre los componentes. Si un componente cambia por dentro pero
respeta su contrato, los demás no se enteran.

Todos los canales van sobre **TLS**: las direcciones son `https://` (o AMQPS para la mensajería) y el
cliente verifica el certificado del servidor contra la CA interna. Ver
[`arquitectura.md`](arquitectura.md#seguridad).

## 1. App del tutor ↔ API Backend (REST sobre HTTPS, síncrono)

Base: `https://<servidor>:8088/api`. Todo es JSON. Salvo el inicio de sesión, cada petición lleva
`Authorization: Bearer <token JWT>`. Los errores regresan `{"error": "mensaje"}`.

| Método y ruta | Rol | Qué hace | Respuestas |
|---|---|---|---|
| `POST /api/auth/login` | — | Inicia sesión | 200, 400, 401, 429 |
| `GET /api/hijos` | tutor | Hijos del tutor | 200 |
| `GET /api/hijos/{alumnoId}/progreso` | tutor | Materias, tareas, entregas y calificaciones (consulta a Moodle) | 200, 403, 502 |
| `POST /api/hijos/{alumnoId}/tareas/{tareaId}/aval` | tutor | Avala la entrega de una tarea | 201, 403, 404, 409, 502 |
| `GET /api/mensajes` | tutor | Mensajes enviados | 200 |
| `POST /api/mensajes` | tutor | Envía un mensaje a un profesor (llega a su bandeja de Moodle) | 201, 400, 403, 502 |
| `GET /api/alertas` | tutor | Últimas 50 alertas de sus hijos | 200 |
| `POST /api/alertas/{id}/leida` | tutor | Marca una alerta como leída | 200, 404 |
| `GET /api/alertas/stream` | tutor | Canal en tiempo real (Server-Sent Events) | 200 |
| `GET /api/direccion/capturas-pendientes` | direccion | Tareas sin calificar fuera de plazo | 200 |

Códigos: **401** sin sesión o token vencido · **403** el alumno no es hijo del tutor (o rol incorrecto) ·
**409** la regla de negocio no lo permite (ya avalada, sin entregar, no requiere aval) ·
**502** Moodle no respondió · **429** demasiados intentos fallidos de inicio de sesión: la respuesta
trae el encabezado `Retry-After` con los segundos que faltan para poder volver a intentar.

`alumnoId`, `tareaId`, `materiaId` y `profesorId` son los identificadores de Moodle.

**Inicio de sesión**

```json
// POST /api/auth/login
{ "correo": "maria.torres@correo.test", "clave": "..." }

// 200
{ "token": "eyJ...", "nombre": "María Torres Aguilar", "rol": "tutor", "expiraEn": "2026-12-10T01:00:00Z" }
```

**Progreso**

```json
// GET /api/hijos/7/progreso
{
  "alumno": { "id": 7, "nombre": "Ana López Torres", "matricula": "A2026001" },
  "consultadoEn": "2026-12-09T17:00:00Z",
  "materias": [
    {
      "id": 2, "clave": "MAT1A", "nombre": "Matemáticas 1° A", "promedio": 93.5,
      "profesores": [ { "id": 4, "nombre": "Laura García Ruiz" } ],
      "tareas": [
        {
          "id": 2, "nombre": "Proyecto: Geometría en casa",
          "fechaLimite": "2026-11-29T17:00:00Z",
          "entregada": true, "fechaEntrega": "2026-11-27T17:00:00Z",
          "calificacion": 92.0, "puntosMaximos": 100.0,
          "requiereAval": true,
          "aval": { "fecha": "2026-12-09T17:05:00Z", "tutor": "María Torres Aguilar" }
        }
      ]
    }
  ]
}
```

`promedio` va de 0 a 100 y es `null` si la materia aún no tiene calificaciones. `calificacion` es `null`
si el profesor no ha calificado. `aval` es `null` si no se ha avalado.

**Mensaje a un profesor**

```json
// POST /api/mensajes
{ "alumnoId": 7, "materiaId": 2, "profesorId": 4, "texto": "¿Cuándo es el examen?" }

// 201
{ "id": 1, "alumno": "Ana López Torres", "materia": "Matemáticas 1° A",
  "profesor": "Laura García Ruiz", "texto": "¿Cuándo es el examen?", "enviadoEn": "2026-12-09T17:10:00Z" }
```

**Canal en tiempo real** (`GET /api/alertas/stream`, `text/event-stream`). Cada evento es una línea
`data:` con un JSON:

```
data: {"tipo":"latido","alerta":null}

data: {"tipo":"alerta","alerta":{"id":5,"alumnoId":7,"alumno":"Ana López Torres","materia":"Matemáticas 1° A","calificacionAnterior":93.5,"calificacion":66.0,"tipo":"BAJA","mensaje":"La calificación de Ana López Torres en Matemáticas 1° A bajó de 93.5 a 66. Está por debajo del mínimo aprobatorio (70).","creadaEn":"2026-12-09T17:20:00Z","leida":false}}
```

`latido` se manda cada 20 s para mantener abierta la conexión. `alerta.tipo` es `BAJA` (bajó 5 puntos
o más) o `REPROBATORIA` (quedó debajo de 70).

## 2. API Backend y Adaptador → Moodle (REST sobre HTTPS, síncrono)

`POST https://moodle:8080/webservice/rest/server.php`, cuerpo `application/x-www-form-urlencoded` con
`wstoken`, `wsfunction`, `moodlewsrestformat=json` y los parámetros de la función. Las listas van como
`nombre[0]`, `nombre[1]`… Moodle responde errores con HTTP 200 y `{"exception", "errorcode", "message"}`.

Funciones permitidas al token (el servicio externo «Integración Escolar» rechaza cualquier otra):

| Función de Moodle | Quién la usa | Para qué |
|---|---|---|
| `core_webservice_get_site_info` | ambos | Comprobar conexión y token |
| `core_user_get_users_by_field` | Backend | Buscar al alumno por nombre de usuario |
| `core_enrol_get_users_courses` | Backend | Materias de un alumno |
| `core_course_get_courses` | Adaptador | Todas las materias |
| `core_enrol_get_enrolled_users` | ambos | Profesores de una materia |
| `mod_assign_get_assignments` | ambos | Tareas (fechas, descripción) |
| `mod_assign_get_submissions` | ambos | Entregas y si ya están calificadas |
| `gradereport_user_get_grade_items` | ambos | Calificaciones por tarea y de la materia |
| `core_message_send_instant_messages` | Backend | Entregar el mensaje del tutor al profesor |
| `core_comment_add_comments` | Backend | Dejar constancia del aval en la entrega |

Convenciones acordadas con la escuela (se capturan en Moodle, no en nuestro sistema):

- **Matrícula** del alumno = campo *Número de ID* del usuario.
- **Clave de la materia** = *nombre corto* del curso (p. ej. `MAT1A`).
- Una tarea **requiere aval** si su descripción contiene `#aval-tutor`.
- **Plazo para calificar** = campo *Recordarme calificar antes de* de la tarea; si está vacío, fecha de
  entrega + 5 días.

## 3. Mensajes en RabbitMQ (AMQP sobre TLS, asíncrono)

Conexión AMQPS a `rabbitmq:5671` con usuario y contraseña. Exchange **`escuela.direct`** (tipo *direct*, durable). Mensajes JSON en UTF-8, persistentes.

| Routing key | Quién publica | Colas que la reciben | Quién consume |
|---|---|---|---|
| `calificaciones` | Adaptador | `control-escolar.calificaciones` | Adaptador (entrega a Control Escolar) |
| | | `backend.calificaciones` | API Backend (alertas) |
| `capturas` | Adaptador | `backend.capturas` | API Backend (control de capturas) |

**`calificaciones`** — un mensaje por alumno y materia en cada corrida:

```json
{
  "id": "0b6c…",
  "periodo": "2026-2",
  "extraidaEn": "2026-12-09T17:00:00Z",
  "alumno":  { "moodleId": 7, "matricula": "A2026001", "nombre": "Ana López Torres" },
  "materia": { "moodleId": 2, "clave": "MAT1A", "nombre": "Matemáticas 1° A" },
  "calificacion": 93.5
}
```

**`capturas`** — un mensaje por corrida con la fotografía completa (lista vacía = todos al corriente):

```json
{
  "id": "7d1e…",
  "generadoEn": "2026-12-09T17:00:00Z",
  "pendientes": [
    {
      "materia": { "moodleId": 3, "clave": "ESP1A", "nombre": "Español 1° A" },
      "tareaId": 5, "tarea": "Reporte de lectura",
      "profesores": ["Carlos Mendoza Vega"],
      "fechaLimiteCaptura": "2026-12-06T17:00:00Z",
      "entregasSinCalificar": 4, "diasDeRetraso": 3
    }
  ]
}
```

Garantías: entrega **al menos una vez** (confirmación del productor + `ack` manual del consumidor).
Por eso todos los consumidores son **idempotentes**: procesar dos veces el mismo mensaje deja el mismo
resultado.

## 4. Adaptador → Control Escolar (HTTPS)

`POST https://control-escolar:8083/api/calificaciones` con `X-API-Key: <llave>`.

```json
{ "matricula": "A2026001", "alumno": "Ana López Torres", "claveMateria": "MAT1A",
  "materia": "Matemáticas 1° A", "periodo": "2026-2", "calificacion": 9.4 }
```

| Respuesta | Significado | Qué hace el Adaptador |
|---|---|---|
| 201 `{"estado":"REGISTRADA"}` | Calificación nueva | Confirma el mensaje (`ack`) |
| 200 `{"estado":"ACTUALIZADA"}` | Cambió la calificación | `ack` |
| 200 `{"estado":"SIN_CAMBIOS"}` | Ya la tenía igual | `ack` |
| 400 / 401 | Datos inválidos o llave incorrecta | Descarta el mensaje y lo registra en el log |
| Sin respuesta, 408, 429 o 5xx | Control Escolar caído u ocupado | Regresa el mensaje a la cola y reintenta en 5 s |

Traducción que hace el Adaptador: usuario de Moodle → matrícula · curso de Moodle → clave de materia ·
escala 0–100 → escala 0–10 con un decimal (93.5 → 9.4).
