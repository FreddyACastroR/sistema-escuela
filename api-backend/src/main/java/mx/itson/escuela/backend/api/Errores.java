package mx.itson.escuela.backend.api;

import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import mx.itson.escuela.backend.moodle.MoodleException;
import org.jboss.logging.Logger;
import org.jboss.resteasy.reactive.server.ServerExceptionMapper;

/** Convierte las excepciones en respuestas JSON con el código HTTP correcto. */
public class Errores {

    private static final Logger LOG = Logger.getLogger(Errores.class);

    @ServerExceptionMapper
    public Response errorDeNegocio(ErrorApi e) {
        Response.ResponseBuilder respuesta = Response.status(e.getEstado())
                .type(MediaType.APPLICATION_JSON)
                .entity(new Dto.ErrorDto(e.getMessage()));
        if (e.getReintentarEnSegundos() > 0) {
            respuesta.header("Retry-After", e.getReintentarEnSegundos());
        }
        return respuesta.build();
    }

    /** Moodle no respondió o rechazó la llamada: 502 Bad Gateway (el problema está "detrás" del Backend). */
    @ServerExceptionMapper
    public Response errorDeMoodle(MoodleException e) {
        LOG.errorf("Fallo al llamar a Moodle [%s]: %s", e.getCodigo(), e.getMessage());
        return Response.status(502)
                .type(MediaType.APPLICATION_JSON)
                .entity(new Dto.ErrorDto("Moodle no está disponible en este momento. Intenta de nuevo en unos minutos."))
                .build();
    }
}
