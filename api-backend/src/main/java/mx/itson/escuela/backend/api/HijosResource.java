package mx.itson.escuela.backend.api;

import jakarta.annotation.security.RolesAllowed;
import jakarta.inject.Inject;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import java.util.List;
import mx.itson.escuela.backend.modelo.Aval;
import mx.itson.escuela.backend.modelo.Hijo;
import mx.itson.escuela.backend.modelo.Tutor;
import mx.itson.escuela.backend.seguridad.Sesion;
import mx.itson.escuela.backend.servicios.AvalServicio;
import mx.itson.escuela.backend.servicios.HijoServicio;
import mx.itson.escuela.backend.servicios.ProgresoServicio;

/**
 * Progreso académico y avales. Solo para tutores con sesión iniciada.
 * Cada operación verifica que el alumno sea hijo del tutor que la pide.
 */
@Path("/api/hijos")
@Produces(MediaType.APPLICATION_JSON)
@RolesAllowed(Tutor.ROL_TUTOR)
public class HijosResource {

    @Inject
    Sesion sesion;

    @Inject
    HijoServicio hijos;

    @Inject
    ProgresoServicio progreso;

    @Inject
    AvalServicio avales;

    /** Hijos del tutor que inició sesión. */
    @GET
    public List<Dto.HijoDto> misHijos() {
        return hijos.hijosDe(sesion.tutorId()).stream()
                .map(h -> new Dto.HijoDto(h.moodleId, h.nombre, h.matricula))
                .toList();
    }

    /** Materias, tareas, entregas y calificaciones de un hijo, consultadas a Moodle en el momento. */
    @GET
    @Path("/{alumnoId}/progreso")
    public Dto.ProgresoDto progreso(@PathParam("alumnoId") long alumnoId) {
        Hijo hijo = hijos.exigirHijo(sesion.tutorId(), alumnoId);
        return progreso.progreso(hijo);
    }

    /** El tutor avala la entrega de una tarea. */
    @POST
    @Path("/{alumnoId}/tareas/{tareaId}/aval")
    public Response avalar(@PathParam("alumnoId") long alumnoId, @PathParam("tareaId") long tareaId) {
        Hijo hijo = hijos.exigirHijo(sesion.tutorId(), alumnoId);
        Aval aval = avales.avalar(hijo, tareaId, sesion.tutorId(), sesion.nombre());
        return Response.status(Response.Status.CREATED)
                .entity(new Dto.AvalDto(aval.fecha, aval.tutorNombre))
                .build();
    }
}
