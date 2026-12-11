package mx.itson.escuela.backend.api;

import io.smallrye.common.annotation.Blocking;
import io.smallrye.mutiny.Multi;
import jakarta.annotation.security.RolesAllowed;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import java.time.Duration;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import mx.itson.escuela.backend.mensajeria.DifusorAlertas;
import mx.itson.escuela.backend.modelo.Alerta;
import mx.itson.escuela.backend.modelo.Hijo;
import mx.itson.escuela.backend.modelo.Tutor;
import mx.itson.escuela.backend.seguridad.Sesion;
import mx.itson.escuela.backend.servicios.HijoServicio;
import org.jboss.resteasy.reactive.RestStreamElementType;

/** Alertas de bajo rendimiento de los hijos del tutor. */
@Path("/api/alertas")
@Produces(MediaType.APPLICATION_JSON)
@RolesAllowed(Tutor.ROL_TUTOR)
public class AlertasResource {

    @Inject
    Sesion sesion;

    @Inject
    HijoServicio hijos;

    @Inject
    DifusorAlertas difusor;

    /** Últimas alertas (máximo 50), de la más reciente a la más antigua. */
    @GET
    public List<Dto.AlertaDto> alertas() {
        return Alerta.deAlumnos(idsDeMisHijos()).stream().map(AlertasResource::dto).toList();
    }

    @POST
    @Path("/{id}/leida")
    @Transactional
    public Dto.AlertaDto marcarLeida(@PathParam("id") long id) {
        Alerta alerta = Alerta.findById(id);
        if (alerta == null || !idsDeMisHijos().contains(alerta.alumnoMoodleId)) {
            throw new ErrorApi(404, "La alerta no existe.");
        }
        alerta.leida = true;
        return dto(alerta);
    }

    /**
     * CANAL EN TIEMPO REAL (Server-Sent Events): la app abre esta conexión y la deja abierta; el servidor
     * escribe un evento cada vez que hay una alerta nueva para alguno de los hijos del tutor.
     * Es comunicación ASÍNCRONA del servidor hacia el cliente: la app no pregunta, se le avisa.
     *
     * Cada 20 segundos se manda un "latido" para que la conexión no se cierre por inactividad.
     */
    @GET
    @Path("/stream")
    @Blocking
    @Produces(MediaType.SERVER_SENT_EVENTS)
    @RestStreamElementType(MediaType.APPLICATION_JSON)
    public Multi<Dto.EventoDto> enTiempoReal() {
        Set<Long> misHijos = idsDeMisHijos();

        Multi<Dto.EventoDto> alertas = difusor.flujo()
                .onOverflow().buffer(256)
                .filter(alerta -> misHijos.contains(alerta.alumnoId()))
                .map(alerta -> new Dto.EventoDto("alerta", alerta));

        Multi<Dto.EventoDto> latidos = Multi.createFrom().ticks().every(Duration.ofSeconds(20))
                .onOverflow().drop()
                .map(tic -> new Dto.EventoDto("latido", null));

        return Multi.createBy().merging().streams(alertas, latidos);
    }

    private Set<Long> idsDeMisHijos() {
        return hijos.hijosDe(sesion.tutorId()).stream().map((Hijo h) -> h.moodleId).collect(Collectors.toSet());
    }

    public static Dto.AlertaDto dto(Alerta a) {
        return new Dto.AlertaDto(a.id, a.alumnoMoodleId, a.alumnoNombre, a.materiaNombre, a.calificacionAnterior,
                a.calificacion, a.tipo, a.mensaje, a.creadaEn, a.leida);
    }
}
