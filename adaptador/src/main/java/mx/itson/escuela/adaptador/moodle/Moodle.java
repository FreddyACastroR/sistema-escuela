package mx.itson.escuela.adaptador.moodle;

import com.fasterxml.jackson.databind.JsonNode;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import javax.net.ssl.SSLContext;

/**
 * Operaciones de Moodle que usa el sistema, ya traducidas a objetos propios.
 *
 * Esta clase es la única que sabe cómo se llaman las funciones de Moodle y qué forma tienen sus
 * respuestas. El resto del sistema trabaja con Curso, Tarea, Entrega, Boleta, etc.
 * Si Moodle cambia su API, solo se modifica este archivo (integración a nivel de aplicación:
 * nunca se lee la base de datos de Moodle).
 *
 * Cada función usada aquí está en la lista del servicio externo "Integración Escolar"
 * (ver moodle/init/10-aprovisionar.php); Moodle rechaza cualquier otra.
 */
public class Moodle {

    /** Etiqueta que el profesor escribe en la descripción de una tarea para pedir el aval del tutor. */
    public static final String ETIQUETA_AVAL = "#aval-tutor";

    /** Alumno o profesor. La matrícula es el campo "idnumber" de Moodle. */
    public record Usuario(long id, String username, String nombre, String matricula) {
    }

    /** Materia. La clave es el "nombre corto" de Moodle (por ejemplo MAT1A). */
    public record Curso(long id, String clave, String nombre) {
    }

    /** Tarea de una materia. Las fechas vienen en segundos desde 1970 (0 = sin fecha). */
    public record Tarea(long id, long cmid, long cursoId, String nombre, String descripcion,
            long fechaLimite, long fechaLimiteCaptura, double puntosMaximos) {

        public boolean requiereAval() {
            return descripcion != null && descripcion.contains(ETIQUETA_AVAL);
        }
    }

    /** Entrega de un alumno a una tarea. */
    public record Entrega(long id, long tareaId, long alumnoId, String estado, long fecha, boolean calificada) {

        public boolean entregada() {
            return "submitted".equals(estado);
        }
    }

    /**
     * Calificaciones de un alumno en una materia.
     *
     * @param promedio  calificación final de la materia en escala 0-100, o null si aún no tiene ninguna
     * @param porTarea  id de tarea -> puntos obtenidos (solo las tareas ya calificadas)
     */
    public record Boleta(long cursoId, long alumnoId, String alumnoNombre, String matricula,
            Double promedio, Map<Long, Double> porTarea) {
    }

    private final MoodleCliente cliente;

    public Moodle(String urlBase, String token, SSLContext tls) {
        this.cliente = new MoodleCliente(urlBase, token, Duration.ofSeconds(20), tls);
    }

    // ------------------------------------------------------------------------------------------
    // Usuarios y materias
    // ------------------------------------------------------------------------------------------

    /** Busca un usuario por su nombre de usuario. Regresa null si no existe. */
    public Usuario usuarioPorUsername(String username) {
        JsonNode r = cliente.llamar("core_user_get_users_by_field",
                Parametros.nuevos().con("field", "username").lista("values", List.of(username)).mapa());
        if (!r.isArray() || r.isEmpty()) {
            return null;
        }
        return usuario(r.get(0));
    }

    /** Todas las materias del sitio (sin la portada). */
    public List<Curso> cursos() {
        JsonNode r = cliente.llamar("core_course_get_courses", Map.of());
        List<Curso> cursos = new ArrayList<>();
        for (JsonNode c : r) {
            if ("site".equals(c.path("format").asText()) || c.path("id").asLong() == 1) {
                continue; // la portada del sitio también es un "curso" para Moodle
            }
            cursos.add(curso(c));
        }
        return cursos;
    }

    /** Materias en las que está inscrito un alumno. */
    public List<Curso> cursosDeUsuario(long usuarioId) {
        JsonNode r = cliente.llamar("core_enrol_get_users_courses",
                Parametros.nuevos().con("userid", usuarioId).mapa());
        List<Curso> cursos = new ArrayList<>();
        for (JsonNode c : r) {
            cursos.add(curso(c));
        }
        return cursos;
    }

    /** Profesores de una materia. */
    public List<Usuario> profesoresDeCurso(long cursoId) {
        JsonNode r = cliente.llamar("core_enrol_get_enrolled_users",
                Parametros.nuevos().con("courseid", cursoId).mapa());
        List<Usuario> profesores = new ArrayList<>();
        for (JsonNode u : r) {
            for (JsonNode rol : u.path("roles")) {
                String nombreRol = rol.path("shortname").asText();
                if ("editingteacher".equals(nombreRol) || "teacher".equals(nombreRol)) {
                    profesores.add(usuario(u));
                    break;
                }
            }
        }
        return profesores;
    }

    // ------------------------------------------------------------------------------------------
    // Tareas, entregas y calificaciones
    // ------------------------------------------------------------------------------------------

    /** Tareas de las materias indicadas. */
    public List<Tarea> tareasDeCursos(Collection<Long> cursoIds) {
        List<Tarea> tareas = new ArrayList<>();
        if (cursoIds.isEmpty()) {
            return tareas;
        }
        JsonNode r = cliente.llamar("mod_assign_get_assignments",
                Parametros.nuevos().lista("courseids", cursoIds).con("includenotenrolledcourses", 1).mapa());
        for (JsonNode c : r.path("courses")) {
            for (JsonNode a : c.path("assignments")) {
                tareas.add(new Tarea(
                        a.path("id").asLong(),
                        a.path("cmid").asLong(),
                        a.path("course").asLong(),
                        a.path("name").asText(),
                        a.path("intro").asText(""),
                        a.path("duedate").asLong(),
                        a.path("gradingduedate").asLong(),
                        a.path("grade").asDouble()));
            }
        }
        return tareas;
    }

    /** Entregas de todos los alumnos a las tareas indicadas. */
    public List<Entrega> entregas(Collection<Long> tareaIds) {
        List<Entrega> entregas = new ArrayList<>();
        if (tareaIds.isEmpty()) {
            return entregas;
        }
        JsonNode r = cliente.llamar("mod_assign_get_submissions",
                Parametros.nuevos().lista("assignmentids", tareaIds).mapa());
        for (JsonNode a : r.path("assignments")) {
            long tareaId = a.path("assignmentid").asLong();
            for (JsonNode s : a.path("submissions")) {
                entregas.add(new Entrega(
                        s.path("id").asLong(),
                        tareaId,
                        s.path("userid").asLong(),
                        s.path("status").asText(),
                        s.path("timemodified").asLong(),
                        "graded".equals(s.path("gradingstatus").asText())));
            }
        }
        return entregas;
    }

    /** Boleta de un alumno en una materia. Regresa null si el alumno no está en la materia. */
    public Boleta boleta(long cursoId, long alumnoId) {
        JsonNode r = cliente.llamar("gradereport_user_get_grade_items",
                Parametros.nuevos().con("courseid", cursoId).con("userid", alumnoId).mapa());
        JsonNode lista = r.path("usergrades");
        return lista.isEmpty() ? null : boleta(lista.get(0));
    }

    /** Boletas de todos los alumnos de una materia. */
    public List<Boleta> boletasDeCurso(long cursoId) {
        JsonNode r = cliente.llamar("gradereport_user_get_grade_items",
                Parametros.nuevos().con("courseid", cursoId).mapa());
        List<Boleta> boletas = new ArrayList<>();
        for (JsonNode u : r.path("usergrades")) {
            boletas.add(boleta(u));
        }
        return boletas;
    }

    // ------------------------------------------------------------------------------------------
    // Escrituras: mensajes y constancia del aval
    // ------------------------------------------------------------------------------------------

    /**
     * Envía un mensaje a la bandeja de Moodle de un usuario (lo ve al entrar a Moodle).
     *
     * @return id del mensaje en Moodle
     */
    public long enviarMensaje(long paraUsuarioId, String texto) {
        JsonNode r = cliente.llamar("core_message_send_instant_messages", Parametros.nuevos()
                .con("messages[0][touserid]", paraUsuarioId)
                .con("messages[0][text]", texto)
                .con("messages[0][textformat]", 2) // 2 = texto plano: Moodle no interpreta HTML
                .mapa());
        JsonNode primero = r.path(0);
        long id = primero.path("msgid").asLong(-1);
        if (id < 0) {
            throw new MoodleException("mensaje",
                    "Moodle no aceptó el mensaje: " + primero.path("errormessage").asText("sin detalle"));
        }
        return id;
    }

    /** Agrega un comentario a la entrega de un alumno (el profesor lo ve al revisar la entrega). */
    public void comentarEntrega(long cmid, long entregaId, String texto) {
        cliente.llamar("core_comment_add_comments", Parametros.nuevos()
                .con("comments[0][contextlevel]", "module")
                .con("comments[0][instanceid]", cmid)
                .con("comments[0][component]", "assignsubmission_comments")
                .con("comments[0][area]", "submission_comments")
                .con("comments[0][itemid]", entregaId)
                .con("comments[0][content]", texto)
                .mapa());
    }

    /** Comprueba que Moodle responde y que el token es válido. Regresa la versión de Moodle. */
    public String version() {
        return cliente.llamar("core_webservice_get_site_info", Map.of()).path("release").asText();
    }

    // ------------------------------------------------------------------------------------------
    // Traducción de las respuestas de Moodle
    // ------------------------------------------------------------------------------------------

    private static Usuario usuario(JsonNode u) {
        return new Usuario(u.path("id").asLong(), u.path("username").asText(null),
                u.path("fullname").asText(), u.path("idnumber").asText(""));
    }

    private static Curso curso(JsonNode c) {
        return new Curso(c.path("id").asLong(), c.path("shortname").asText(), c.path("fullname").asText());
    }

    private static Boleta boleta(JsonNode u) {
        Map<Long, Double> porTarea = new HashMap<>();
        Double promedio = null;
        for (JsonNode g : u.path("gradeitems")) {
            JsonNode puntos = g.path("graderaw");
            if (puntos.isMissingNode() || puntos.isNull()) {
                continue; // sin calificar
            }
            String tipo = g.path("itemtype").asText();
            if ("mod".equals(tipo) && "assign".equals(g.path("itemmodule").asText())) {
                porTarea.put(g.path("iteminstance").asLong(), puntos.asDouble());
            } else if ("course".equals(tipo)) {
                // El total de la materia se convierte a escala 0-100.
                double minimo = g.path("grademin").asDouble(0);
                double maximo = g.path("grademax").asDouble(100);
                if (maximo > minimo) {
                    promedio = Math.round((puntos.asDouble() - minimo) / (maximo - minimo) * 1000.0) / 10.0;
                }
            }
        }
        return new Boleta(u.path("courseid").asLong(), u.path("userid").asLong(),
                u.path("userfullname").asText(), u.path("useridnumber").asText(""), promedio, porTarea);
    }
}
