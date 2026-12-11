package mx.itson.escuela.backend.api;

import jakarta.annotation.security.RolesAllowed;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import java.time.Instant;
import java.util.List;
import mx.itson.escuela.backend.modelo.Hijo;
import mx.itson.escuela.backend.modelo.Mensaje;
import mx.itson.escuela.backend.modelo.Tutor;
import mx.itson.escuela.backend.moodle.Moodle;
import mx.itson.escuela.backend.seguridad.Sesion;
import mx.itson.escuela.backend.servicios.HijoServicio;
import mx.itson.escuela.backend.servicios.ProgresoServicio;

/**
 * Mensajes y preguntas de los tutores a los profesores.
 * El Backend entrega el mensaje en la bandeja de Moodle del profesor (los profesores solo usan Moodle).
 */
@Path("/api/mensajes")
@Produces(MediaType.APPLICATION_JSON)
@Consumes(MediaType.APPLICATION_JSON)
@RolesAllowed(Tutor.ROL_TUTOR)
public class MensajesResource {

    private static final int LARGO_MAXIMO = 1000;

    @Inject
    Sesion sesion;

    @Inject
    HijoServicio hijos;

    @Inject
    ProgresoServicio progreso;

    @Inject
    Moodle moodle;

    /** Mensajes enviados por el tutor, del más reciente al más antiguo. */
    @GET
    public List<Dto.MensajeDto> enviados() {
        return Mensaje.deTutor(sesion.tutorId()).stream().map(MensajesResource::dto).toList();
    }

    @POST
    @Transactional
    public Response enviar(Dto.NuevoMensaje nuevo) {
        if (nuevo == null || nuevo.alumnoId() == null || nuevo.materiaId() == null || nuevo.profesorId() == null) {
            throw new ErrorApi(400, "Faltan datos: alumno, materia y profesor son obligatorios.");
        }
        String texto = nuevo.texto() == null ? "" : nuevo.texto().trim();
        if (texto.isEmpty()) {
            throw new ErrorApi(400, "Escribe el mensaje.");
        }
        if (texto.length() > LARGO_MAXIMO) {
            throw new ErrorApi(400, "El mensaje no puede pasar de " + LARGO_MAXIMO + " caracteres.");
        }

        // 1) El alumno debe ser hijo del tutor.
        Hijo hijo = hijos.exigirHijo(sesion.tutorId(), nuevo.alumnoId());

        // 2) La materia debe ser del alumno y el destinatario debe ser profesor de esa materia.
        //    Así la app no puede usarse para escribirle a cualquier usuario de Moodle.
        Moodle.Curso materia = moodle.cursosDeUsuario(hijo.moodleId).stream()
                .filter(c -> c.id() == nuevo.materiaId())
                .findFirst()
                .orElseThrow(() -> new ErrorApi(403, "El alumno no está inscrito en esa materia."));
        Moodle.Usuario profesor = progreso.profesoresDe(materia.id()).stream()
                .filter(p -> p.id() == nuevo.profesorId())
                .findFirst()
                .orElseThrow(() -> new ErrorApi(403, "El destinatario no es profesor de esa materia."));

        // 3) Entrega en Moodle (llamada síncrona). Si Moodle falla, no se guarda nada y la app recibe el error.
        String encabezado = "Mensaje del tutor " + sesion.nombre() + " (alumno: " + hijo.nombre
                + ", materia: " + materia.nombre() + ") enviado desde la App Escolar:";
        long idEnMoodle = moodle.enviarMensaje(profesor.id(), encabezado + "\n\n" + texto);

        Mensaje mensaje = new Mensaje();
        mensaje.tutorId = sesion.tutorId();
        mensaje.alumnoMoodleId = hijo.moodleId;
        mensaje.alumnoNombre = hijo.nombre;
        mensaje.materiaId = materia.id();
        mensaje.materiaNombre = materia.nombre();
        mensaje.profesorMoodleId = profesor.id();
        mensaje.profesorNombre = profesor.nombre();
        mensaje.texto = texto;
        mensaje.enviadoEn = Instant.now();
        mensaje.moodleMensajeId = idEnMoodle;
        mensaje.persist();

        return Response.status(Response.Status.CREATED).entity(dto(mensaje)).build();
    }

    private static Dto.MensajeDto dto(Mensaje m) {
        return new Dto.MensajeDto(m.id, m.alumnoNombre, m.materiaNombre, m.profesorNombre, m.texto, m.enviadoEn);
    }
}
