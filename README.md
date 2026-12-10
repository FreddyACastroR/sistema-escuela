# Sistema Escuela · Prueba de concepto

Proyecto final de **Sistemas Distribuidos** (ITSON). Caso de estudio: una secundaria que usa Moodle
quiere integrar a los tutores y enviar las calificaciones al sistema de Control Escolar, **sin dejar
de usar Moodle y sin modificarlo**.

**Equipo:** Katia Ximena Návarez Espinoza · Jesús Rodrigo Villegas Arguelles · Freddy Ali Castro Roman

## Qué demuestra

| # | Comunicación | Tipo | Tecnología |
|---|---|---|---|
| 1 | App del tutor → API Backend | Síncrona (petición/respuesta) | REST + JSON, token JWT |
| 2 | API Backend → Moodle | Síncrona | REST (Web Services de Moodle) |
| 3 | Adaptador → Moodle (extracción periódica) | Síncrona, disparada por temporizador | REST (Web Services de Moodle) |
| 4 | Adaptador → Control Escolar | **Asíncrona**, persistente | RabbitMQ (exchange direct) + HTTP |
| 5 | Adaptador → API Backend (alertas y capturas tardías) | **Asíncrona**, persistente | RabbitMQ (exchange direct) |
| 6 | API Backend → App del tutor (alerta) | **Asíncrona**, servidor → cliente | Server-Sent Events |

El detalle de cada una (formatos, colas, por qué se eligió) está en [`docs/arquitectura.md`](docs/arquitectura.md)
y [`docs/contratos.md`](docs/contratos.md).

## Componentes

| Carpeta | Qué es | Puerto |
|---|---|---|
| `moodle/` | Configuración automática y datos de prueba de un **Moodle 4.5 real** (no se toca su código) | 8080 |
| `api-backend/` | **API Backend Escolar** (Quarkus): avales, progreso, mensajes y alertas para la app | 8081 |
| `adaptador/` | **Adaptador de Sincronización de Calificaciones** (Quarkus): extrae de Moodle y publica en RabbitMQ | 8082 |
| `control-escolar/` | Sistema de **Control Escolar simulado** (Quarkus) con su propia base de datos | 8083 |
| `app-tutor/` | **App del tutor**: cliente web tipo móvil servido por nginx | 8088 |
| — | RabbitMQ (consola de administración) | 15672 |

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
moodle-1  | [moodle] Moodle is ready at http://localhost:8080
```

Para apagar: `docker compose down`. Para **borrar todo y empezar de cero** (bases de datos incluidas):
`docker compose down -v`.

## Direcciones y cuentas de prueba

Las contraseñas son las del archivo `.env`.

| Qué | Dirección | Usuario | Contraseña (variable) |
|---|---|---|---|
| App del tutor | http://localhost:8088 | `maria.torres@correo.test` (Ana y Luis) | `TUTOR_DEMO_PASSWORD` |
| | | `jorge.ramirez@correo.test` (Sofía) | `TUTOR_DEMO_PASSWORD` |
| | | `patricia.cruz@correo.test` (Diego) | `TUTOR_DEMO_PASSWORD` |
| App, vista de dirección | http://localhost:8088 | `direccion@escuela.test` | `TUTOR_DEMO_PASSWORD` |
| Moodle, profesores | http://localhost:8080 | `prof.garcia` (Matemáticas), `prof.mendoza` (Español), `prof.rios` (Ciencias) | `MOODLE_DEMO_PASSWORD` |
| Moodle, alumnos | http://localhost:8080 | `ana.lopez`, `luis.lopez`, `sofia.ramirez`, `diego.herrera` | `MOODLE_DEMO_PASSWORD` |
| Moodle, administrador | http://localhost:8080 | `admin` | `MOODLE_ADMIN_PASSWORD` |
| Control Escolar (consulta) | http://localhost:8083 | — | — |
| RabbitMQ (consola) | http://localhost:15672 | `RABBITMQ_USER` | `RABBITMQ_PASSWORD` |
| Documentación del API | http://localhost:8081/q/swagger-ui | — | — |
| Estado del Adaptador | http://localhost:8082/api/sincronizacion/estado | — | — |

Para abrir la app desde un **celular** en la misma red wifi: `http://IP-DE-LA-COMPUTADORA:8088`.

## Guion de demostración

1. **Progreso (REST síncrono).** Entra a la app como María. Se ven las materias, tareas, entregas y
   calificaciones de Ana, consultadas a Moodle en ese momento. Cambia a Luis con el selector.
2. **Aval de una tarea.** En Matemáticas, «Proyecto: Geometría en casa» → *Avalar entrega*.
   En Moodle, entra como `prof.garcia` → Matemáticas → esa tarea → *Ver todas las entregas* → Ana:
   en los comentarios de la entrega aparece la constancia del aval.
3. **Mensaje a un profesor.** Pestaña *Mensajes* → escribe a la profesora de Matemáticas. En Moodle,
   `prof.garcia` lo recibe en su bandeja de mensajes (ícono de globo, arriba a la derecha).
4. **Envío periódico y asíncrono a Control Escolar.** Abre http://localhost:8083: están las
   calificaciones en escala 0–10 y la columna «Veces recibida» crece con cada corrida. En la consola
   de RabbitMQ (*Queues and Streams*) se ven las tres colas y el exchange `escuela.direct`.
5. **Control Escolar caído.** `docker compose stop control-escolar`. En RabbitMQ la cola
   `control-escolar.calificaciones` empieza a **acumular** mensajes (*Ready*) mientras Moodle y la app
   siguen funcionando. `docker compose start control-escolar`: la cola se vacía sola y no se pierde nada.
6. **Alerta de bajo rendimiento (tiempo real).** Deja la app abierta con María. En Moodle, como
   `prof.garcia`, cambia una calificación de Ana a 40 (tarea → *Ver todas las entregas* → *Calificación*).
   En la siguiente corrida del Adaptador aparece el aviso en la app, sin recargar la página.
7. **Profesores que no capturaron a tiempo.** Entra a la app como `direccion@escuela.test`: aparece
   «Reporte de lectura» de Español (4 entregas sin calificar, plazo vencido). Califícalas en Moodle como
   `prof.mendoza` y, tras la siguiente corrida, la lista queda vacía.

Para no esperar a la siguiente corrida del Adaptador:

```bash
curl -X POST -H "X-API-Key: <ADAPTADOR_API_KEY del .env>" http://localhost:8082/api/sincronizacion/ejecutar
```

## Comandos útiles

```bash
docker compose logs -f adaptador api-backend     # ver qué está pasando
docker compose ps                                # estado de los contenedores
docker compose up --build api-backend            # recompilar solo un servicio después de cambiarlo
docker compose exec -u www-data moodle php /docker-entrypoint-init.d/10-aprovisionar.php   # repetir la carga de Moodle
```

## Seguridad incluida

- Sesión de tutores con **JWT firmado (RS256)**; las llaves se generan al arrancar y viven en un volumen.
- **Autorización por tutor**: cada petición verifica que el alumno sea hijo de quien la hace.
- Contraseñas guardadas con **BCrypt**.
- Cuenta de servicio de Moodle con **permisos mínimos** (10 capacidades, verificadas una por una) y un
  servicio externo con **lista cerrada de 10 funciones**.
- **Llaves de API** entre Adaptador y Control Escolar; credenciales propias en RabbitMQ.
- **Redes separadas**: cada base de datos solo es alcanzable por su aplicación. El puerto AMQP y las
  bases de datos no se publican; las consolas internas solo escuchan en `127.0.0.1`.
- Secretos fuera del repositorio (`.env`).

Pendiente para el tercer avance: **cifrado TLS** en los canales (HTTPS y AMQPS). Ver
[`docs/arquitectura.md`](docs/arquitectura.md#seguridad).

## Solución de problemas

| Síntoma | Qué revisar |
|---|---|
| La app dice «Moodle no está disponible» | Moodle sigue instalándose: `docker compose logs -f moodle` |
| `port is already allocated` | Otro programa usa ese puerto; ciérralo o cambia el puerto izquierdo en `docker-compose.yml` |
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
- La app del tutor, en un navegador simulado, con los datos reales que produce el Backend.
- `docker-compose.yml` es válido (`docker compose config`).

Verificado con Docker (Docker Desktop 29 en Windows 11, 9 de diciembre de 2026), partiendo de cero con
`cp .env.example .env` y `docker compose up --build`:

- Los tres servicios compilan con Quarkus 3.15.1 y los nueve contenedores arrancan sin cambios al código.
- La imagen `oksigenia/moodle:4.5` instala Moodle 4.5.17, carga `moodle/config` y ejecuta
  `10-aprovisionar.php` una sola vez; un segundo arranque (`down` y `up`, sin `-v`) conserva todo.
- Los siete pasos del guion, contra el API a través de nginx y con la app en un Chromium real: progreso,
  aval (el comentario queda en la entrega), mensaje (llega a la bandeja del profesor), envío a Control
  Escolar, cola que acumula con Control Escolar apagado (48 mensajes) y se vacía sin pérdidas al
  encenderlo, alerta que llega a la app sin recargar y lista de capturas tardías que se vacía.
- RabbitMQ en vivo: las tres colas y sus *bindings*, reintentos cada 5 s y reconexión de productor y
  consumidores después de reiniciar el broker.
- El canal de alertas (Server-Sent Events) a través de nginx: latidos cada 20 s y la alerta en el mismo
  segundo en que el Backend la genera.

Pendiente: en esa verificación las calificaciones se capturaron como el profesor con la función de Moodle
que usa su formulario (`assign::save_grade`), no con clics en la interfaz web de Moodle, y la app no se
probó desde un celular. Conviene repetir a mano los pasos 2, 3, 6 y 7 en el navegador antes de presentar.
