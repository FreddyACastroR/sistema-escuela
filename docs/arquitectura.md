# Arquitectura de la prueba de concepto

Este documento explica **cómo quedó** la prueba de concepto y **por qué** se eligió cada tipo de
comunicación. Sirve de base para el documento del segundo y tercer avance.

> Los nombres de los tipos de comunicación (síncrona/asíncrona, transitoria/persistente) siguen la
> clasificación clásica de sistemas distribuidos. Ajusten los términos a los que usó el profesor en clase.

## Vista general

```
 Alumnos / profesores                         Tutores (celular o PC)
 [navegador]                                  [navegador: App Escolar]
      | HTTP                                        | HTTP: REST + SSE
      v                                             v
+------------------+                    +---------------------------------------------+
| Servidor Moodle  |  <---- REST -----  | Servidor de Aplicaciones                    |
|  Moodle 4.5      |  (Web Services)    |   app-tutor (nginx) --/api--> API Backend   |
|  BD Moodle       |  <---- REST -----  |   Adaptador          RabbitMQ   BD Backend  |
+------------------+                    +----------------------|----------------------+
                                                               | HTTP + llave de API
                                                               v
                                                +-----------------------------+
                                                | Servidor Control Escolar    |
                                                |  Control Escolar (simulado) |
                                                |  BD Control Escolar         |
                                                +-----------------------------+
```

Los diagramas UML de componentes y de despliegue están en [`diagramas/`](diagramas/).

## Qué cambió respecto al primer avance

| Primer avance | Prueba de concepto | Por qué |
|---|---|---|
| El envío a Control Escolar era «asíncrono» solo porque se reintentaba en la siguiente corrida | Hay una **cola de mensajes** (RabbitMQ) entre el Adaptador y Control Escolar | Con la cola el envío es asíncrono de verdad: el emisor no espera al receptor y los mensajes no se pierden si el receptor está apagado |
| El Backend revisaba las calificaciones para generar alertas, sin decir cuándo | El Backend **consume de una cola** las mismas calificaciones que extrae el Adaptador | Una sola extracción de Moodle alimenta dos usos (Control Escolar y alertas) |
| El Adaptador escribía las materias sin calificar en la BD del Backend | El Adaptador **publica un reporte** y el Backend lo guarda | Dos servicios no comparten base de datos; el Adaptador queda sin estado |
| La alerta llegaba por un servicio externo de notificaciones push | La alerta llega por **Server-Sent Events** desde el Backend | El cliente es una app web; el canal en tiempo real no depende de un tercero |
| Los profesores no tenían forma de ver los mensajes de los tutores | El mensaje se entrega en la **bandeja de Moodle** del profesor | Los profesores solo usan Moodle |
| App móvil nativa | **App web tipo móvil** servida por nginx | Suficiente para probar las comunicaciones; se abre desde el celular |

## Componentes

| Componente | Responsabilidad | Tecnología |
|---|---|---|
| **Plataforma Moodle** | Material, tareas, entregas y calificaciones. No se modifica | Moodle 4.5 LTS (imagen `oksigenia/moodle`), MariaDB |
| **App del tutor** | Interfaz del tutor: progreso, avales, mensajes, alertas. También la vista de dirección | HTML + JavaScript, servida por nginx |
| **API Backend Escolar** | Único punto de entrada de la app. Autentica al tutor, consulta a Moodle, guarda avales/mensajes/alertas, empuja alertas | Quarkus 3.15, PostgreSQL |
| **Adaptador de Sincronización** | Extrae periódicamente de Moodle, publica en la cola, entrega a Control Escolar traduciendo el formato, detecta capturas tardías | Quarkus 3.15 (sin base de datos) |
| **Broker de mensajes** | Recibe, guarda y reparte los mensajes entre Adaptador, Backend y Control Escolar | RabbitMQ 4 |
| **Sistema de Control Escolar** | Sistema externo existente. En la prueba es una simulación con su propio formato y BD | Quarkus 3.15, PostgreSQL |

## Tipos de comunicación y su justificación

### 1. App del tutor → API Backend · REST sobre HTTP · síncrona, transitoria

El tutor toca algo y espera el resultado en pantalla: es una interacción de petición/respuesta. REST
con JSON es lo natural para un cliente web o móvil, no guarda estado en el servidor (cada petición
lleva su token) y se puede probar con cualquier herramienta.

### 2. API Backend → Moodle · REST (Web Services de Moodle) · síncrona, transitoria

El progreso que ve el tutor debe ser el **actual**, así que el Backend le pregunta a Moodle en el
momento, sin guardar copia. Se usa la API de Moodle y no su base de datos (*integración a nivel de
aplicación*): si Moodle cambia cómo guarda sus datos, nuestro sistema no se entera. Costo aceptado: si
Moodle no responde, esa consulta falla (la app muestra el aviso y permite reintentar).

### 3. Adaptador → Moodle · REST · síncrona, iniciada por un temporizador

Control Escolar necesita las calificaciones «de forma periódica». El Adaptador las pide cada cierto
tiempo (*polling*) porque Moodle no avisa cuando cambia una calificación, y hacerlo avisar habría
requerido instalarle un plugin, es decir, modificarlo. Si Moodle no responde, la corrida se descarta y
se repite completa en el siguiente periodo.

### 4. Adaptador → Control Escolar · cola de mensajes (RabbitMQ, AMQP) · asíncrona, persistente

Es el requisito central del caso. Se eligió mensajería con cola porque:

- **Desacopla en el tiempo.** El Adaptador publica y termina; no necesita que Control Escolar esté
  encendido. Si está caído, los mensajes esperan en la cola.
- **No se pierde nada.** Cola durable + mensajes persistentes + confirmación del productor + `ack`
  manual del consumidor. Un mensaje solo sale de la cola cuando Control Escolar respondió que lo registró.
- **Reintento sin lógica extra.** Si la entrega falla, el mensaje regresa a la cola (`nack` con
  `requeue`) y se reintenta a los 5 segundos.
- **Control Escolar no se modifica.** Él solo expone su interfaz HTTP; quien consume la cola y le
  entrega en su formato es el propio Adaptador.

Entrega *al menos una vez*: un mensaje puede repetirse, por eso Control Escolar identifica cada
calificación por (matrícula, materia, periodo) y repetirla no crea duplicados.

### 5. Adaptador → API Backend · RabbitMQ, paradigma *Routing* (exchange direct) · asíncrona, persistente

El Adaptador publica cada evento **una sola vez** con una *routing key*; el exchange lo copia a las colas
cuyo *binding* coincide:

- `calificaciones` → llega a **dos** colas: la de Control Escolar y la del Backend (alertas).
- `capturas` → llega solo a la cola del Backend (control de profesores).

Así el Adaptador no conoce a sus consumidores, y agregar otro (por ejemplo, un tablero para dirección)
es crear una cola más, sin tocar al Adaptador.

### 6. API Backend → App del tutor · Server-Sent Events · asíncrona, servidor → cliente

La alerta debe llegar cuando ocurre, sin que el tutor recargue. La app mantiene abierta una conexión
HTTP y el servidor escribe en ella cada alerta. Se eligió SSE frente a WebSocket porque el flujo es en
un solo sentido (servidor → cliente), viaja por HTTP normal y pasa por el mismo nginx. Si la conexión
se cae, la app se reconecta sola y pide las alertas que se haya perdido (todas quedan guardadas).

## Flujos principales

**Avalar una tarea.** App → `POST /api/hijos/{alumno}/tareas/{tarea}/aval` → el Backend verifica en
Moodle que la tarea pide aval y que ya fue entregada → guarda el aval en su BD → deja un comentario en
la entrega dentro de Moodle para que el profesor lo vea.

**Sincronización periódica.** Temporizador → el Adaptador lee de Moodle las calificaciones de todas las
materias → publica una por alumno y materia (`calificaciones`) → revisa qué tareas vencidas siguen sin
calificar y publica el reporte (`capturas`).

**Entrega a Control Escolar.** Cola `control-escolar.calificaciones` → el Adaptador traduce (matrícula,
clave, escala 0–10) → `POST` a Control Escolar → `ack` si respondió bien; si no, `nack` y reintento.

**Alerta.** Cola `backend.calificaciones` → el Backend compara con la última calificación conocida → si
bajó 5 puntos o más, o cayó debajo de 70, guarda la alerta y la empuja por SSE a los tutores de ese alumno.

## Seguridad

Lo que ya está en la prueba de concepto:

| Canal o recurso | Amenaza | Medida |
|---|---|---|
| App → Backend | Alguien se hace pasar por un tutor | Inicio de sesión con contraseña (guardada con BCrypt) y **token JWT firmado con RS256** que caduca en 8 h |
| App → Backend | Un tutor consulta a un alumno que no es su hijo | **Autorización en cada petición**: el id del tutor sale del token, nunca de la URL; se responde 403 |
| App (navegador) | Inyección de código (XSS) | La app escribe los datos como texto, nunca como HTML; política CSP en nginx |
| Backend/Adaptador → Moodle | Robo o abuso del token | Usuario de servicio con **10 permisos** (no es administrador, no puede calificar) y servicio con **10 funciones** permitidas; token fuera del repositorio |
| Backend → Moodle (mensajes) | Usar la app para escribirle a cualquier usuario de Moodle | El Backend comprueba que el destinatario sea profesor de una materia del alumno |
| Adaptador → Control Escolar | Un tercero registra calificaciones falsas | **Llave de API** en cada petición, comparada en tiempo constante |
| RabbitMQ | Publicar o leer mensajes sin permiso | Usuario y contraseña propios (no `guest`); el puerto AMQP **no se publica** fuera de Docker |
| Bases de datos | Acceso directo saltándose las aplicaciones | **Redes internas separadas**: cada BD solo es alcanzable por su aplicación; la BD de Moodle es inalcanzable para nuestros servicios |
| Consolas internas | Acceso desde la red local | RabbitMQ, Swagger, Adaptador y Control Escolar solo escuchan en `127.0.0.1` |
| Contenedores | Escalar privilegios | Los servicios propios corren con un usuario sin privilegios |

Pendiente para el tercer avance (cifrado de los canales):

1. **HTTPS** en la app (nginx con certificado) para que el token y los datos no viajen en claro.
2. **HTTPS** hacia Moodle y hacia Control Escolar.
3. **AMQPS** (TLS) en RabbitMQ.
4. Límite de intentos de inicio de sesión.

## Decisiones y límites conocidos

- **Los tutores no son usuarios de Moodle.** Se registran en la BD del Backend y se relacionan con el
  nombre de usuario de sus hijos en Moodle.
- **Mensajes en un solo sentido.** El mensaje del tutor llega a la bandeja de Moodle del profesor desde
  la cuenta «Mensajería Tutores». La respuesta del profesor de vuelta a la app queda fuera del alcance.
- **Cada corrida envía todas las calificaciones**, no solo las que cambiaron. Es más simple y seguro
  (si se pierde una corrida, la siguiente lo corrige); los consumidores ignoran lo que no cambió.
- **Mensajes que Control Escolar rechaza** (datos inválidos) se descartan y quedan en el log. En
  producción irían a una cola de mensajes muertos para revisarlos.
- **Control Escolar es una simulación**: solo implementa la recepción de calificaciones y una pantalla
  de consulta.
