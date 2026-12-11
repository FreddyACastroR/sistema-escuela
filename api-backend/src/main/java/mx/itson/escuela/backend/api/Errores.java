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
        return respuesta(e.getEstado(), e.getMessage());
    }

    /** Moodle no respondió o rechazó la llamada: 502 Bad Gateway (el problema está "detrás" del Backend). */
    @ServerExceptionMapper
    public Response errorDeMoodle(MoodleException e) {
        LOG.errorf("Fallo al llamar a Moodle [%s]: %s", e.getCodigo(), e.getMessage());
        return respuesta(502, "Moodle no está disponible en este momento. Intenta de nuevo en unos minutos.");
    }

    private static Response respuesta(int estado, String mensaje) {
        return Response.status(estado)
                .type(MediaType.APPLICATION_JSON)
                .entity(new Dto.ErrorDto(mensaje))
                .build();
    }
}
