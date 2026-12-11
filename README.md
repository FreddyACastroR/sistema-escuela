# Sistema Escuela · Prueba de concepto

Proyecto final de **Sistemas Distribuidos** (ITSON). Caso de estudio: una secundaria que usa Moodle
quiere integrar a los tutores y enviar las calificaciones al sistema de Control Escolar, **sin dejar
de usar Moodle y sin modificarlo**.

**Equipo:** Katia Ximena Návarez Espinoza · Jesús Rodrigo Villegas Arguelles · Freddy Ali Castro Roman

## Qué demuestra

| # | Comunicación | Tipo | Tecnología |
|---|---|---|---|
| 1 | App del tutor → API Backend | Síncrona (petición/respuesta) | REST + JSON sobre HTTPS, token JWT |
| 2 | API Backend → Moodle | Síncrona | REST (Web Services de Moodle) sobre HTTPS |
| 3 | Adaptador → Moodle (extracción periódica) | Síncrona, disparada por temporizador | REST (Web Services de Moodle) sobre HTTPS |
| 4 | Adaptador → Control Escolar | **Asíncrona**, persistente | RabbitMQ (exchange direct, AMQPS) + HTTPS |
| 5 | Adaptador → API Backend (alertas y capturas tardías) | **Asíncrona**, persistente | RabbitMQ (exchange direct, AMQPS) |
| 6 | API Backend → App del tutor (alerta) | **Asíncrona**, servidor → cliente | Server-Sent Events sobre HTTPS |

**Todos los canales van cifrados con TLS** (HTTPS y AMQPS) con certificados de una autoridad
certificadora propia; ningún puerto atiende en claro.

El detalle de cada una (formatos, colas, por qué se eligió, cómo se protege) está en
[`docs/arquitectura.md`](docs/arquitectura.md) y [`docs/contratos.md`](docs/contratos.md).

## Componentes

| Carpeta | Qué es | Puerto |
|---|---|---|
| `moodle/` | Configuración automática y datos de prueba de un **Moodle 4.5 real** (no se toca su código) | 8080 |
| `api-backend/` | **API Backend Escolar** (Quarkus): avales, progreso, mensajes y alertas para la app | 8081 |
| `adaptador/` | **Adaptador de Sincronización de Calificaciones** (Quarkus): extrae de Moodle y publica en RabbitMQ | 8082 |
| `control-escolar/` | Sistema de **Control Escolar simulado** (Quarkus) con su propia base de datos | 8083 |
| `app-tutor/` | **App del tutor**: cliente web tipo móvil servido por nginx | 8088 |
| `rabbitmq/` | Configuración TLS de **RabbitMQ** (mensajería en el 5671, sin publicar; consola de administración) | 15671 |
| `pki/` | **Autoridad certificadora interna**: emite el certificado TLS de cada servicio al arrancar | — |

## Cómo se levanta

Requisitos: **Docker Desktop** (con Docker Compose) y unos 4 GB de RAM libres. No hace falta instalar
Java, Maven ni Moodle: todo se compila y corre dentro de contenedores.

```bash
cp .env.example .env            # o:  bash scripts/generar-env.sh   (genera secretos propios)
docker compose up --build
```

La **primera vez tarda entre 5 y 10 minutos**: Maven descarga dependencias, y Moodle se instala y carga
los datos de prueba. Está listo cuando en los registros aparece:

```
moodle-1  | [escuela] Listo. Datos de prueba cargados.
moodle-1  | [moodle] Moodle is ready at https://localhost:8080
```

Lo primero que corre es el contenedor `pki`: crea la autoridad certificadora, emite un certificado
para cada servicio y termina (en `docker compose ps -a` aparece como `Exited (0)`; es lo esperado).

Para apagar: `docker compose down`. Para **borrar todo y empezar de cero** (bases de datos y
certificados incluidos): `docker compose down -v`.

> **Si vienes del segundo avance** (todo por HTTP): `docker compose up --build` basta; los datos que
> ya tenías se conservan y Moodle cambia solo a HTTPS. Las direcciones son las mismas, pero ahora con
> `https://`. Para tener los datos de prueba limpios, empieza de cero con `docker compose down -v`.

### El certificado en el navegador

Los certificados los firma una autoridad propia que el navegador no conoce, así que la primera vez
muestra «La conexión no es privada». Hay dos formas de seguir:

- **Rápida:** *Configuración avanzada* → *Continuar a localhost*. La conexión va cifrada igual, pero
  el navegador marca el sitio como «No seguro».
- **Con candado:** instala el certificado de la autoridad, que `pki` deja en
  `certificados/ca-escuela.crt` (es público, no es un secreto). En Windows, desde PowerShell en la
  carpeta del proyecto:

  ```powershell
  certutil -user -addstore Root certificados\ca-escuela.crt     # Windows pide confirmar
  ```

  Cierra y vuelve a abrir el navegador. Para quitarlo al terminar:

  ```powershell
  certutil -user -delstore Root "CA Sistema Escuela (demo)"
  ```

  Si haces `docker compose down -v` se crea una autoridad nueva: quita el certificado anterior e
  instala el nuevo.

## Direcciones y cuentas de prueba

Las contraseñas son las del archivo `.env`.

| Qué | Dirección | Usuario | Contraseña (variable) |
|---|---|---|---|
| App del tutor | https://localhost:8088 | `maria.torres@correo.test` (Ana y Luis) | `TUTOR_DEMO_PASSWORD` |
| | | `jorge.ramirez@correo.test` (Sofía) | `TUTOR_DEMO_PASSWORD` |
| | | `patricia.cruz@correo.test` (Diego) | `TUTOR_DEMO_PASSWORD` |
| App, vista de dirección | https://localhost:8088 | `direccion@escuela.test` | `TUTOR_DEMO_PASSWORD` |
| Moodle, profesores | https://localhost:8080 | `prof.garcia` (Matemáticas), `prof.mendoza` (Español), `prof.rios` (Ciencias) | `MOODLE_DEMO_PASSWORD` |
| Moodle, alumnos | https://localhost:8080 | `ana.lopez`, `luis.lopez`, `sofia.ramirez`, `diego.herrera` | `MOODLE_DEMO_PASSWORD` |
| Moodle, administrador | https://localhost:8080 | `admin` | `MOODLE_ADMIN_PASSWORD` |
| Control Escolar (consulta) | https://localhost:8083 | — | — |
| RabbitMQ (consola) | https://localhost:15671 | `RABBITMQ_USER` | `RABBITMQ_PASSWORD` |
| Documentación del API | https://localhost:8081/q/swagger-ui | — | — |
| Estado del Adaptador | https://localhost:8082/api/sincronizacion/estado | — | — |

Para abrir la app desde un **celular** en la misma red wifi: `https://IP-DE-LA-COMPUTADORA:8088`. Para
que el certificado valga para esa dirección, pon `TLS_NOMBRES_EXTRA=IP:<esa IP>` en `.env` y vuelve a
levantar (`docker compose up -d`); el celular mostrará la advertencia de autoridad desconocida.

## Guion de demostración

1. **Progreso (REST síncrono).** Entra a la app como María. Se ven las materias, tareas, entregas y
   calificaciones de Ana, consultadas a Moodle en ese momento. Cambia a Luis con el selector.
2. **Aval de una tarea.** En Matemáticas, «Proyecto: Geometría en casa» → *Avalar entrega*.
   En Moodle, entra como `prof.garcia` → Matemáticas → esa tarea → pestaña *Entregas* → Ana:
   en los comentarios de la entrega aparece la constancia del aval.
3. **Mensaje a un profesor.** Pestaña *Mensajes* → escribe a la profesora de Matemáticas. En Moodle,
   `prof.garcia` lo recibe en su bandeja de mensajes (ícono de globo, arriba a la derecha).
4. **Envío periódico y asíncrono a Control Escolar.** Abre https://localhost:8083: están las
   calificaciones en escala 0–10 y la columna «Veces recibida» crece con cada corrida. En la consola
   de RabbitMQ (*Queues and Streams*) se ven las tres colas y el exchange `escuela.direct`.
5. **Control Escolar caído.** `docker compose stop control-escolar`. En RabbitMQ la cola
   `control-escolar.calificaciones` empieza a **acumular** mensajes (*Ready*) mientras Moodle y la app
   siguen funcionando. `docker compose start control-escolar`: la cola se vacía sola y no se pierde nada.
6. **Alerta de bajo rendimiento (tiempo real).** Deja la app abierta con María. En Moodle, como
   `prof.garcia`, cambia una calificación de Ana a 40 (tarea → pestaña *Entregas* → Ana → *Calificar*).
   En la siguiente corrida del Adaptador aparece el aviso en la app, sin recargar la página.
7. **Profesores que no capturaron a tiempo.** Entra a la app como `direccion@escuela.test`: aparece
   «Reporte de lectura» de Español (4 entregas sin calificar, plazo vencido). Califícalas en Moodle como
   `prof.mendoza` y, tras la siguiente corrida, la lista queda vacía.
8. **Seguridad de los canales.** Ver [Cómo comprobar la seguridad](#cómo-comprobar-la-seguridad).

Para no esperar a la siguiente corrida del Adaptador (PowerShell, desde la carpeta del proyecto):

```powershell
curl.exe --ssl-no-revoke --cacert certificados\ca-escuela.crt -X POST -H "X-API-Key: <ADAPTADOR_API_KEY del .env>" https://localhost:8082/api/sincronizacion/ejecutar
```

`--cacert` hace que `curl` confíe solo en la autoridad del proyecto. `--ssl-no-revoke` se necesita en
Windows porque esa autoridad de demostración no publica lista de revocación.

## Comandos útiles

```bash
docker compose logs -f adaptador api-backend     # ver qué está pasando
docker compose ps                                # estado de los contenedores
docker compose logs pki                          # qué certificados se emitieron
docker compose up --build api-backend            # recompilar solo un servicio después de cambiarlo
docker compose exec -u www-data moodle php /docker-entrypoint-init.d/10-aprovisionar.php   # repetir la carga de Moodle
```

## Seguridad incluida

Canales (la justificación de cada medida está en [`docs/arquitectura.md`](docs/arquitectura.md#seguridad)):

- **TLS 1.2/1.3 en todos los canales**: HTTPS en la app, el API Backend, el Adaptador, Control Escolar
  y Moodle; **AMQPS** en RabbitMQ. Ningún puerto atiende en claro: los servicios no abren puerto HTTP,
  RabbitMQ no abre el 5672 y nginx redirige `http://` a `https://`.
- **Autoridad certificadora interna** (`pki/`): emite un certificado por servicio. Cada cliente
  (nginx, API Backend, Adaptador) **verifica** el certificado del servidor contra esa autoridad y
  no confía en ninguna otra. Cada llave privada vive en un volumen propio de su servicio.

Identidad y permisos:

- Sesión de tutores con **JWT firmado (RS256)**; las llaves se generan al arrancar y viven en un volumen.
- **Autorización por tutor**: cada petición verifica que el alumno sea hijo de quien la hace.
- Contraseñas guardadas con **BCrypt** y **límite de intentos** de inicio de sesión (5 fallos → bloqueo).
- Cuenta de servicio de Moodle con **permisos mínimos** (10 capacidades, verificadas una por una) y un
  servicio externo con **lista cerrada de 10 funciones**.
- **Llaves de API** entre Adaptador y Control Escolar; credenciales propias en RabbitMQ.

Red y secretos:

- **Redes separadas**: cada base de datos solo es alcanzable por su aplicación. El puerto de
  mensajería y las bases de datos no se publican; las consolas internas solo escuchan en `127.0.0.1`.
- Secretos fuera del repositorio (`.env`); los certificados se generan en cada máquina.

### Cómo comprobar la seguridad

```powershell
# 1. Ya no hay nada en claro
curl.exe -m 5 http://localhost:8083/api/calificaciones      # Empty reply from server
curl.exe -m 5 -i http://localhost:8088/                     # 301 hacia https://

# 2. Un cliente que no confía en la autoridad del proyecto no se conecta
#    (si instalaste el certificado en Windows, este sí conecta: la autoridad ya es de confianza)
curl.exe https://localhost:8083/api/calificaciones

# 3. La mensajería va por TLS: columna ssl = true, protocolo tlsv1.3
docker compose exec rabbitmq rabbitmqctl list_connections user ssl ssl_protocol ssl_cipher
docker compose exec rabbitmq rabbitmq-diagnostics listeners   # solo 5671 (amqp/ssl) y 15671 (https)

# 4. Qué certificado presenta cada servicio
docker compose logs pki
```

Límite de intentos: en la app, escribe mal la contraseña de una cuenta cinco veces; el quinto intento
responde «Demasiados intentos fallidos» y, durante el bloqueo, ni la contraseña correcta entra.

## Solución de problemas

| Síntoma | Qué revisar |
|---|---|
| La app dice «Moodle no está disponible» | Moodle sigue instalándose: `docker compose logs -f moodle` |
| `port is already allocated` | Otro programa usa ese puerto; ciérralo o cambia el puerto izquierdo en `docker-compose.yml` |
| El navegador dice «La conexión no es privada» | Es la autoridad propia: ver [El certificado en el navegador](#el-certificado-en-el-navegador) |
| `http://localhost:8080` responde «Bad Request» | Ese puerto ahora es HTTPS: usa `https://localhost:8080` |
| Instalé el certificado y el navegador sigue advirtiendo | Cierra todas las ventanas del navegador. Si hiciste `down -v`, la autoridad es nueva: quita el certificado anterior e instala el actual |
| Un servicio registra `PKIX path building failed` o `certificate verify failed` | Su volumen `tls-*` quedó con certificados de otra autoridad: `docker compose down -v` y vuelve a levantar |
| `curl` dice `the revocation status is unknown` | Falta `--ssl-no-revoke` (ver arriba) |
| El Adaptador registra «Moodle respondió HTTP 303» | No se cargó `moodle/config/50-escuela.php`; revisa el volumen `./moodle/config` |
| Cambié `MOODLE_WS_TOKEN` en `.env` y Moodle lo rechaza | Recrea los contenedores (`docker compose up -d`) y repite la carga de Moodle (comando de arriba) |
| No llegan las alertas en tiempo real | El indicador de la app debe decir «alertas en tiempo real»; revisa `docker compose logs api-backend` |

## Estado de la prueba de concepto

Verificado contra un **Moodle 4.5.17 real** (instalado fuera de Docker):

- `moodle/init/10-aprovisionar.php`: instala limpio, se puede repetir sin duplicar y deja el rol con 10
  permisos y el servicio con 10 funciones. Se comprobó que al quitar cualquiera de los permisos falla
  alguna llamada.
- El cliente de Moodle en Java (`Moodle.java`) y la lógica real del Backend y del Adaptador: progreso,
  aval (el comentario aparece en la entrega), mensaje (llega a la bandeja del profesor), extracción de
  las 12 calificaciones, detección de la captura tardía y traducción a la escala de Control Escolar.

Verificado con Docker (Docker Desktop 29 en Windows 11, 9 de diciembre de 2026), partiendo de cero con
`cp .env.example .env` y `docker compose up --build`, todavía por HTTP:

- Los siete pasos del guion, contra el API a través de nginx y con la app en un Chromium real.
- RabbitMQ en vivo: las tres colas y sus *bindings*, reintentos cada 5 s y reconexión de productor y
  consumidores después de reiniciar el broker.

Verificado con Docker el 11 de diciembre de 2026, partiendo de cero, **con todos los canales en TLS**:

- El contenedor `pki` crea la autoridad y emite los seis certificados; los nueve servicios arrancan.
- Los tres servicios Quarkus atienden solo por HTTPS; RabbitMQ solo abre el 5671 (AMQPS) y el 15671
  (consola HTTPS); las tres conexiones de mensajería aparecen con `ssl = true` y `tlsv1.3`.
- Moodle 4.5.17 atiende por HTTPS en el 8080 (cookie de sesión `Secure` y `HttpOnly`); al puerto en
  claro responde 400 desde el navegador y 403 por la red interna.
- Por HTTP ya no responde nada: respuesta vacía en los servicios Quarkus y redirección 301 en la app.
- Con los canales cifrados: progreso, aval, mensaje (llega a la bandeja del profesor), sincronización
  de las 12 calificaciones, cola que acumula con Control Escolar apagado y se vacía sin pérdidas al
  encenderlo, y alerta que llega a la app en un Chromium real sin recargar la página.
- Límite de intentos: cuatro respuestas 401, la quinta 429 con `Retry-After`, y durante el bloqueo se
  rechaza también la contraseña correcta; las demás cuentas siguen entrando.
- Autorización: 403 al pedir un alumno ajeno, 401 sin token, 401 en Control Escolar sin llave de API.
- Arranque sobre los datos del segundo avance, sin `down -v`: Moodle pasa a HTTPS y la sincronización
  vuelve a funcionar sin más cambios.

Pendiente: en esas verificaciones las calificaciones se capturaron como el profesor con la función de
Moodle que usa su formulario (`assign::save_grade`), no con clics en la interfaz web; el navegador de
la prueba no tenía instalada la autoridad (se probó aceptando el certificado), y la app no se probó
desde un celular.
