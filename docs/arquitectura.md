# Arquitectura de la prueba de concepto

Este documento explica **cómo quedó** la prueba de concepto: los dos diagramas UML elemento por
elemento, **por qué** se eligió cada tipo de comunicación y **qué estrategia de seguridad** protege
cada canal. Es la base del documento del tercer avance.

> Los nombres de los tipos de comunicación (síncrona/asíncrona, transitoria/persistente) siguen la
> clasificación clásica de sistemas distribuidos. Ajusten los términos a los que usó el profesor en clase.

## Vista general

```
 Alumnos / profesores                         Tutores (celular o PC)
 [navegador]                                  [navegador: App Escolar]
      | HTTPS                                       | HTTPS: REST + SSE
      v                                             v
+------------------+                    +---------------------------------------------+
| Servidor Moodle  |  <---- HTTPS ----  | Servidor de Aplicaciones                    |
|  Moodle 4.5      |  (Web Services)    |   app-tutor (nginx) --HTTPS--> API Backend  |
|  BD Moodle       |  <---- HTTPS ----  |   Adaptador   RabbitMQ (AMQPS)   BD Backend |
+------------------+                    +----------------------|----------------------+
                                                               | HTTPS + llave de API
                                                               v
                                                +-----------------------------+
                                                | Servidor Control Escolar    |
                                                |  Control Escolar (simulado) |
                                                |  BD Control Escolar         |
                                                +-----------------------------+
```

Todos los canales entre componentes van cifrados con TLS; los certificados los emite una autoridad
certificadora (CA) interna. Los diagramas UML están en [`diagramas/`](diagramas/).

## Qué cambió respecto al primer avance

| Primer avance | Prueba de concepto | Por qué |
|---|---|---|
| El envío a Control Escolar era «asíncrono» solo porque se reintentaba en la siguiente corrida | Hay una **cola de mensajes** (RabbitMQ) entre el Adaptador y Control Escolar | Con la cola el envío es asíncrono de verdad: el emisor no espera al receptor y los mensajes no se pierden si el receptor está apagado |
| El Backend revisaba las calificaciones para generar alertas, sin decir cuándo | El Backend **consume de una cola** las mismas calificaciones que extrae el Adaptador | Una sola extracción de Moodle alimenta dos usos (Control Escolar y alertas) |
| El Adaptador escribía las materias sin calificar en la BD del Backend | El Adaptador **publica un reporte** y el Backend lo guarda | Dos servicios no comparten base de datos; el Adaptador queda sin estado |
| La alerta llegaba por un servicio externo de notificaciones push | La alerta llega por **Server-Sent Events** desde el Backend | El cliente es una app web; el canal en tiempo real no depende de un tercero |
| Los profesores no tenían forma de ver los mensajes de los tutores | El mensaje se entrega en la **bandeja de Moodle** del profesor | Los profesores solo usan Moodle |
| App móvil nativa | **App web tipo móvil** servida por nginx | Suficiente para probar las comunicaciones; se abre desde el celular |

Y respecto al segundo avance: **todos los canales pasaron de HTTP/AMQP a HTTPS/AMQPS** con
certificados de una CA propia, y el inicio de sesión tiene **límite de intentos**.

## Diagrama de componentes

![Diagrama de componentes](diagramas/componentes.png)

El diagrama usa la notación de UML 2: cada **componente** es una pieza reemplazable de software; un
círculo es una **interfaz provista** (lo que el componente ofrece), unida a él con línea continua; una
flecha punteada es una **dependencia de uso** (el componente de origen requiere esa interfaz); el
cilindro es un almacén de datos. Los tres **paquetes** separan lo que se construyó de lo que ya existía.
Los números entre paréntesis son las seis comunicaciones que se justifican más abajo.

### Paquete «Componentes nuevos»

| Elemento | Qué representa en el caso |
|---|---|
| **App del Tutor** (componente) | La aplicación con la que el padre o tutor ve el progreso de sus hijos, avala tareas, escribe a los profesores y recibe alertas. También da la vista de dirección (profesores que no capturaron a tiempo). Es HTML y JavaScript que corre en el navegador del celular o la PC |
| **API Backend Escolar** (componente) | El único punto de entrada de la app. Autentica al tutor, verifica que el alumno sea su hijo, consulta a Moodle, guarda avales, mensajes y alertas, y empuja las alertas a la app |
| **Adaptador de Sincronización de Calificaciones** (componente) | Saca periódicamente las calificaciones de Moodle, las publica en el broker, las entrega a Control Escolar traducidas a su formato y detecta qué tareas siguen sin calificar fuera de plazo. No tiene base de datos |
| **Broker de mensajes (RabbitMQ)** (componente) | Recibe los mensajes del Adaptador, los guarda en colas durables y los reparte a quien corresponda. Es lo que vuelve asíncrono y tolerante a fallos el envío a Control Escolar |
| **Autoridad certificadora interna (CA)** (componente) | Emite el certificado TLS de cada componente que provee una interfaz. No participa en los flujos de negocio: es la raíz de confianza con la que cada cliente comprueba que habla con el servidor verdadero |
| **BD Backend Escolar** (almacén) | Datos propios del sistema nuevo: cuentas de tutores, relación tutor–hijo, avales, mensajes enviados, alertas, últimas calificaciones conocidas y capturas pendientes |
| **API REST Tutores** (interfaz provista por el Backend) | Operaciones de petición/respuesta de la app: iniciar sesión, hijos, progreso, avalar, mensajes, alertas. HTTPS con JSON; cada petición lleva el token JWT |
| **Alertas en tiempo real** (interfaz provista por el Backend) | Flujo de eventos que el Backend escribe hacia la app cuando hay una alerta nueva (Server-Sent Events sobre HTTPS, con el mismo token JWT) |
| **Mensajería AMQPS** (interfaz provista por el Broker) | El exchange `escuela.direct` y sus tres colas. Se usa con AMQP 0-9-1 sobre TLS, con usuario y contraseña |

### Paquete «Plataforma existente»

| Elemento | Qué representa en el caso |
|---|---|
| **Plataforma Moodle** (componente) | El Moodle que la secundaria ya usa: materias, tareas, entregas y calificaciones. **No se modifica su código** |
| **Navegador web (alumnos y profesores)** (componente) | El cliente con el que alumnos y profesores siguen usando Moodle como siempre |
| **BD Moodle** (almacén) | La base de datos de Moodle. Ningún componente nuevo la toca: la integración es solo por la API |
| **Portal web** (interfaz provista por Moodle) | Las páginas de Moodle para personas (HTTPS, sesión con cookie) |
| **Web Services Moodle** (interfaz provista por Moodle) | La API oficial de Moodle para otros sistemas (REST sobre HTTPS, con el token de un usuario de servicio) |

### Paquete «Sistema externo existente»

| Elemento | Qué representa en el caso |
|---|---|
| **Sistema de Control Escolar** «legado» (componente) | El sistema de la escuela que lleva el registro oficial de calificaciones. Ya existía y tiene su propio formato; en la prueba es una simulación |
| **BD Control Escolar** (almacén) | Su base de datos, con las calificaciones en escala 0–10 por matrícula, materia y periodo |
| **Registro de calificaciones** (interfaz provista por Control Escolar) | La operación con la que recibe una calificación (HTTPS, con llave de API) |

### Conectores

| Conector | Qué representa |
|---|---|
| (1) App ⇢ API REST Tutores, «usa», síncrona | El tutor toca algo y espera la respuesta en pantalla |
| (6) App ⇢ Alertas en tiempo real, «usa», asíncrona | La app deja abierta una conexión y el Backend le avisa cuando ocurre algo |
| Navegador ⇢ Portal web, «usa», síncrona | Alumnos y profesores usan Moodle directamente; esto no cambió |
| (2) Backend ⇢ Web Services Moodle, «usa», síncrona | El Backend pregunta a Moodle en el momento (tareas, entregas, calificaciones) y escribe en él el mensaje del tutor y la constancia del aval |
| (3) Adaptador ⇢ Web Services Moodle, «usa», síncrona y periódica | Extracción de calificaciones cada cierto tiempo |
| (4)(5) Adaptador ⇢ Mensajería, «publica», asíncrona | Publica cada evento una vez con su *routing key* (`calificaciones` o `capturas`) |
| (4) Adaptador ⇢ Mensajería, «consume» | Toma de la cola `control-escolar.calificaciones` lo que falta entregar |
| (5) Backend ⇢ Mensajería, «consume», asíncrona | Toma de `backend.calificaciones` (alertas) y `backend.capturas` (control de profesores) |
| (4) Adaptador ⇢ Registro de calificaciones, «usa», síncrona con reintento | Entrega a Control Escolar cada calificación ya traducida; si falla, el mensaje regresa a la cola |
| Backend → BD Backend, Moodle → BD Moodle, Control → BD Control | Cada aplicación es la única que usa su base de datos |

## Diagrama de despliegue

![Diagrama de despliegue](diagramas/despliegue.png)

En UML 2 un **nodo** «device» es un equipo físico; un nodo «executionEnvironment» es el software que
ejecuta los artefactos (un navegador, una máquina virtual de Java, un servidor web); un **artefacto**
es el archivo desplegado; y una línea entre nodos es una **ruta de comunicación**, con su protocolo
como estereotipo.

### Nodos (dispositivos físicos)

| Nodo | Qué es en el caso | Qué contiene |
|---|---|---|
| **Dispositivo del tutor (celular o PC)** | El equipo personal del padre o tutor, fuera de la escuela | Un navegador que ejecuta la App Escolar (`index.html`, `app.js`), descargada del Servidor de Aplicaciones |
| **PC / Laptop (alumnos y profesores)** | Los equipos desde los que se usa Moodle | Un navegador; no se instala nada |
| **Servidor de Aplicaciones** | El servidor **nuevo** que se agrega para este proyecto | nginx, las dos aplicaciones Quarkus (API Backend y Adaptador), RabbitMQ, la BD del Backend y el contenedor de la CA |
| **Servidor Moodle (existente)** | El servidor donde la escuela ya tiene Moodle | Apache + PHP con Moodle 4.5 y su base de datos MariaDB |
| **Servidor de Control Escolar (existente, en la escuela)** | El servidor del sistema de Control Escolar | La aplicación de Control Escolar (simulada) y su base de datos PostgreSQL |

### Entornos de ejecución y artefactos

| Entorno de ejecución | Artefacto | Función |
|---|---|---|
| Navegador web (tutor) | App Escolar (`index.html`, `app.js`) | Ejecuta la interfaz del tutor |
| nginx 1.27 | `app-tutor` (archivos estáticos) | Entrega la app por HTTPS y reenvía `/api` al Backend por HTTPS: la app y el API comparten origen y el Backend no queda expuesto |
| JVM 17 + Quarkus | `api-backend.jar` | El API Backend Escolar |
| JVM 17 + Quarkus | `adaptador.jar` | El Adaptador de Sincronización |
| RabbitMQ 4 | exchange `escuela.direct` + 3 colas durables | El broker de mensajes |
| Contenedor `pki` (OpenSSL, de un solo uso, sin red) | CA interna (`ca.key`, `ca.crt`) | Al arrancar emite el certificado de cada entorno y termina |
| PostgreSQL 17 | BD Backend Escolar | Datos del sistema nuevo |
| Apache + PHP 8.3 | Moodle 4.5 LTS | La plataforma existente |
| MariaDB 11.4 | BD Moodle | Datos de Moodle |
| JVM 17 + Quarkus | `control-escolar.jar` (simulado) | El sistema de Control Escolar |
| PostgreSQL 17 | BD Control Escolar | Registro oficial de calificaciones |

### Rutas de comunicación

| Ruta | Protocolo y puerto | Qué viaja |
|---|---|---|
| Navegador del tutor — nginx | «HTTPS» 8088 | La app, las peticiones REST y el flujo de alertas (SSE) |
| nginx — API Backend | «HTTPS» 8081 | Las peticiones `/api` reenviadas; nginx verifica el certificado del Backend |
| Navegador de alumnos y profesores — Moodle | «HTTPS» 8080 | El uso normal de Moodle |
| API Backend — Moodle | «HTTPS» 8080 | Llamadas a los Web Services con el token de servicio |
| Adaptador — Moodle | «HTTPS» 8080 | Extracción periódica de calificaciones |
| Adaptador — RabbitMQ | «AMQPS» 5671 | Publicación de eventos y consumo de la cola de Control Escolar |
| API Backend — RabbitMQ | «AMQPS» 5671 | Consumo de las colas de alertas y de capturas |
| Adaptador — Control Escolar | «HTTPS» 8083 | Calificaciones traducidas, con llave de API |
| Cada aplicación — su base de datos | «TCP» (JDBC 5432 o 3306) por red interna | Consultas SQL. Aplicación y base de datos están en el mismo nodo |

En la prueba de concepto los tres servidores se simulan en una sola computadora con Docker Compose:
cada entorno de ejecución es un contenedor, la red `escuela` hace de red entre servidores y cada base
de datos está en una red interna a la que solo llega su aplicación.

## Tipos de comunicación y su justificación

### 1. App del tutor → API Backend · REST sobre HTTPS · síncrona, transitoria

El tutor toca algo y espera el resultado en pantalla: es una interacción de petición/respuesta. REST
con JSON es lo natural para un cliente web o móvil, no guarda estado en el servidor (cada petición
lleva su token) y se puede probar con cualquier herramienta.

### 2. API Backend → Moodle · REST (Web Services de Moodle) sobre HTTPS · síncrona, transitoria

El progreso que ve el tutor debe ser el **actual**, así que el Backend le pregunta a Moodle en el
momento, sin guardar copia. Se usa la API de Moodle y no su base de datos (*integración a nivel de
aplicación*): si Moodle cambia cómo guarda sus datos, nuestro sistema no se entera. Costo aceptado: si
Moodle no responde, esa consulta falla (la app muestra el aviso y permite reintentar).

### 3. Adaptador → Moodle · REST sobre HTTPS · síncrona, iniciada por un temporizador

Control Escolar necesita las calificaciones «de forma periódica». El Adaptador las pide cada cierto
tiempo (*polling*) porque Moodle no avisa cuando cambia una calificación, y hacerlo avisar habría
requerido instalarle un plugin, es decir, modificarlo. Si Moodle no responde, la corrida se descarta y
se repite completa en el siguiente periodo.

### 4. Adaptador → Control Escolar · cola de mensajes (RabbitMQ, AMQPS) · asíncrona, persistente

Es el requisito central del caso. Se eligió mensajería con cola porque:

- **Desacopla en el tiempo.** El Adaptador publica y termina; no necesita que Control Escolar esté
  encendido. Si está caído, los mensajes esperan en la cola.
- **No se pierde nada.** Cola durable + mensajes persistentes + confirmación del productor + `ack`
  manual del consumidor. Un mensaje solo sale de la cola cuando Control Escolar respondió que lo registró.
- **Reintento sin lógica extra.** Si la entrega falla, el mensaje regresa a la cola (`nack` con
  `requeue`) y se reintenta a los 5 segundos.
- **Control Escolar no se modifica.** Él solo expone su interfaz HTTPS; quien consume la cola y le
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

### 6. API Backend → App del tutor · Server-Sent Events sobre HTTPS · asíncrona, servidor → cliente

La alerta debe llegar cuando ocurre, sin que el tutor recargue. La app mantiene abierta una conexión
HTTPS y el servidor escribe en ella cada alerta. Se eligió SSE frente a WebSocket porque el flujo es en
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

### Qué se protege

Por el sistema viajan datos personales de menores de edad (nombres, matrículas, calificaciones),
credenciales (contraseñas de tutores, token de Moodle, llaves de API) y el **registro oficial** de
calificaciones. Las amenazas que se atienden son cuatro: que alguien **lea** lo que viaja, que lo
**altere**, que **se haga pasar** por un usuario o por un servidor, y que un usuario legítimo acceda a
**datos que no le corresponden**.

### Estrategia: capas

1. **Todo canal va cifrado y el servidor se autentica.** TLS 1.2 o 1.3 en todas las rutas entre
   componentes; ningún puerto atiende en claro. Cada servidor presenta un certificado emitido por la CA
   interna y el cliente lo **verifica** (firma de la CA y nombre del servidor) antes de enviar nada.
2. **Quien llama se identifica dentro del canal cifrado**, con el mecanismo que corresponde a cada
   interfaz: token JWT (tutor), token de servicio (Moodle), llave de API (Control Escolar y operación
   del Adaptador), usuario y contraseña (RabbitMQ).
3. **Mínimo privilegio.** Cada credencial permite solo lo necesario, y cada petición del tutor se
   autoriza contra sus propios hijos.
4. **Aislamiento de red.** Las bases de datos y el puerto de mensajería no son alcanzables desde fuera.
5. **Secretos y llaves fuera del repositorio**, y cada llave privada legible solo por su dueño.

### Canal por canal

| Canal | Qué viaja | Cifrado y autenticación del servidor | Autenticación de quien llama | Autorización y otras medidas |
|---|---|---|---|---|
| (1)(6) Navegador del tutor → nginx → API Backend | Contraseña al iniciar sesión, token, calificaciones, mensajes, alertas | HTTPS en el navegador (certificado de `app-tutor`) y HTTPS de nginx al Backend, con el certificado del Backend verificado contra la CA | Contraseña (guardada con BCrypt) → **token JWT firmado con RS256**, 8 h de vigencia, en el encabezado `Authorization` (también en el canal SSE; nunca en la URL) | El id del tutor sale del token, nunca de la URL: pedir un alumno ajeno responde 403. **Límite de intentos** de inicio de sesión. Encabezados CSP, `nosniff` y `X-Frame-Options`; la app escribe los datos como texto, nunca como HTML |
| Navegador de alumnos y profesores → Moodle | Contraseñas de Moodle, tareas, calificaciones | HTTPS (certificado de `moodle`); el puerto en claro responde 403 | Sesión de Moodle con cookie `Secure` y `HttpOnly` | Los permisos propios de Moodle, sin cambios |
| (2)(3) API Backend y Adaptador → Moodle | Token de servicio, datos de alumnos, calificaciones | HTTPS con el certificado de Moodle verificado contra la CA; el cliente rechaza una URL que no sea `https://` | **Token de un usuario de servicio**, enviado en el cuerpo del POST | El usuario de servicio tiene **10 permisos** (no es administrador, no puede calificar) y el servicio externo admite **10 funciones**. Para los mensajes, el Backend comprueba que el destinatario sea profesor de una materia del alumno |
| (4)(5) Adaptador y API Backend ↔ RabbitMQ | Calificaciones y reportes de capturas | **AMQPS** (TLS) en el 5671; el puerto 5672 en claro no se abre. El cliente verifica el certificado del broker y su nombre | Usuario y contraseña propios (no `guest`), dentro del canal cifrado | El puerto de mensajería **no se publica** fuera de Docker; la consola es HTTPS y solo en `127.0.0.1` |
| (4) Adaptador → Control Escolar | Calificaciones oficiales | HTTPS con el certificado de Control Escolar verificado contra la CA | **Llave de API** en `X-API-Key`, comparada en tiempo constante | Control Escolar valida los datos y es idempotente: repetir un envío no duplica |
| Operación del Adaptador (sincronización manual) | Orden de sincronizar | HTTPS, solo en `127.0.0.1` | Llave de API propia del Adaptador | — |
| Cada aplicación → su base de datos | SQL | Sin TLS: aplicación y base de datos están en el **mismo nodo**, en una red interna de Docker sin salida | Usuario y contraseña | La base de datos de Moodle es inalcanzable para los servicios nuevos |

### Justificación de cada estrategia

**TLS con una CA interna.** El cifrado da confidencialidad e integridad; el certificado da la
identidad del servidor. Se descartaron dos alternativas: certificados *autofirmados* sueltos (cada
cliente tendría que confiar en cada certificado uno por uno, y lo habitual termina siendo desactivar
la verificación, que deja el canal expuesto a un intermediario) y una CA pública (exige un dominio
público, y los servidores de la escuela son internos). Con una CA propia hay **una sola raíz de
confianza**: los servicios confían *solo* en ella, no en las más de cien CA del sistema operativo, así
que un certificado válido emitido por cualquier otra autoridad no sirve para suplantar a un servidor.

**Sin canal en claro, ni como respaldo.** Los servicios propios no abren puerto HTTP, RabbitMQ no abre
el 5672, nginx redirige a `https://` y los clientes Java rechazan configurarse con `http://`. Un
sistema que acepta las dos formas puede ser degradado a la insegura.

**JWT firmado con RS256 para el tutor.** El Backend no guarda sesiones (encaja con REST y permite
tener varias réplicas) y la app es un cliente de un origen distinto al de Moodle. RS256 usa un par de
llaves: solo el Backend tiene la privada con la que se firma, y verificar solo requiere la pública. El
token caduca en 8 horas y se guarda en `sessionStorage`, que se borra al cerrar la pestaña.

**Autorización en el servidor, por recurso.** Autenticar no basta: un tutor con sesión válida no debe
ver al hijo de otro. Por eso cada operación compara el alumno pedido con los hijos del tutor del token.

**Límite de intentos de inicio de sesión.** La contraseña es el eslabón más débil de la app. Tras 5
fallos seguidos la cuenta queda bloqueada desde ese origen (15 minutos por defecto; 1 en la
demostración) y durante el bloqueo ni se compara la contraseña. El mensaje es el mismo exista o no la
cuenta, y la respuesta tarda lo mismo, para no revelar qué correos están registrados.

**Token de servicio con permisos mínimos en Moodle.** Moodle es de la escuela y no se modifica, así
que se usa su mecanismo nativo. El riesgo es que el token se filtre: por eso va en el cuerpo de la
petición (no en la URL, que queda en bitácoras), viaja cifrado, y pertenece a un usuario que solo puede
leer lo necesario, enviar mensajes y comentar entregas. Con ese token no se puede calificar.

**Llave de API hacia Control Escolar.** Es un sistema heredado: se usa el mecanismo más simple que un
sistema así suele ofrecer. La llave sola no bastaría en un canal en claro; con TLS, el Adaptador sabe
que se la entrega al Control Escolar verdadero y nadie puede copiarla en el camino.

**AMQPS con credenciales.** Las colas llevan las calificaciones de todos los alumnos. Aunque en la
prueba el broker está en el mismo nodo que sus clientes, se cifra igual: así el broker puede moverse a
otro servidor sin cambiar el modelo de seguridad.

**Redes internas en lugar de TLS para las bases de datos.** Es la única ruta sin cifrar, y es una
decisión: cada base de datos está en el mismo nodo que su única aplicación, en una red sin salida que
nadie más alcanza. Cifrar un tramo que no sale del servidor añade configuración y certificados sin
reducir un riesgo real. Si una base de datos se moviera a otro servidor, ese canal sí debe llevar TLS.

**Una llave por servicio.** La CA corre en un contenedor sin red que termina al acabar. Cada servicio
recibe su certificado en un volumen propio, con la llave privada legible solo por el usuario con el que
corre; ninguno ve la llave de otro ni la de la CA. Comprometer un servicio no compromete a los demás.

### Dónde está implementado

| Medida | Archivo |
|---|---|
| CA interna y emisión de certificados | `pki/emitir.sh`, servicio `pki` y volúmenes `tls-*` en `docker-compose.yml` |
| HTTPS de la app y de nginx al Backend | `app-tutor/nginx.conf` |
| HTTPS de los servicios Quarkus (sin puerto en claro) | `application.properties` de `api-backend`, `adaptador` y `control-escolar` |
| Confianza solo en la CA interna; rechazo de `http://` | `seguridad/CanalSeguro.java` (Backend y Adaptador) |
| Clientes HTTPS de Moodle y de Control Escolar | `moodle/MoodleCliente.java`, `controlescolar/ControlEscolarCliente.java` |
| AMQPS en el broker | `rabbitmq/20-tls.conf` |
| AMQPS en los clientes | `ConsumidorEventos.java`, `PublicadorEventos.java`, `EntregadorControlEscolar.java` |
| HTTPS de Moodle y rechazo del puerto en claro | variables `MOODLE_URL` y `APACHE_HTTPS_PORT` en `docker-compose.yml`, `moodle/config/50-escuela.php` |
| JWT, BCrypt y límite de intentos | `api/AuthResource.java`, `seguridad/LimiteIntentos.java` |
| Autorización por tutor | `servicios/HijoServicio.java` y los recursos de `api/` |
| Permisos mínimos en Moodle | `moodle/init/10-aprovisionar.php` |
| Llaves de API | `CalificacionesResource.java`, `SincronizacionResource.java` |
| Redes internas y puertos publicados | `docker-compose.yml` |

### Límites conocidos de la seguridad

- **La llave de la CA vive en un volumen de Docker.** En producción estaría fuera de línea o en un
  módulo de seguridad, y los certificados se renovarían de forma automática.
- **No hay revocación de certificados** (CRL ni OCSP): si se filtra una llave hay que reemitir.
- **No hay TLS mutuo.** Los servidores se autentican con certificado y los clientes con credenciales.
  Entre el Adaptador y Control Escolar, que son de áreas distintas, certificados de cliente serían el
  siguiente paso.
- **API Backend y Adaptador comparten el usuario de RabbitMQ.** Lo correcto es un usuario por servicio
  con permisos solo sobre sus colas.
- **El contador de intentos está en memoria**: se pierde al reiniciar el Backend y no se comparte
  entre réplicas.
- **Sin `Strict-Transport-Security`**: con el nombre `localhost` el navegador lo aplicaría a todos los
  puertos de la máquina. Con un dominio real debe activarse.
- **El navegador no conoce la CA interna**: muestra una advertencia hasta que se instala el
  certificado de la CA (`certificados/ca-escuela.crt`). En producción los dos servidores que abre un
  navegador (la app y Moodle) usarían certificados de una CA pública.
- Los valores de `.env.example` son de demostración.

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
