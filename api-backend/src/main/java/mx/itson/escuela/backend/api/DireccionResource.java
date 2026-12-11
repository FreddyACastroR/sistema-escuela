package mx.itson.escuela.backend.api;

import jakarta.annotation.security.RolesAllowed;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import java.util.List;
import mx.itson.escuela.backend.modelo.CapturaPendiente;
import mx.itson.escuela.backend.modelo.Tutor;

/**
 * Control de los profesores que no capturaron calificaciones a tiempo.
 * Solo para personal de dirección / control escolar. La información la detecta el Adaptador
 * y llega aquí por la cola de mensajes.
 */
@Path("/api/direccion")
@Produces(MediaType.APPLICATION_JSON)
@RolesAllowed(Tutor.ROL_DIRECCION)
public class DireccionResource {

    @GET
    @Path("/capturas-pendientes")
    public List<Dto.CapturaDto> capturasPendientes() {
        return CapturaPendiente.todas().stream()
                .map(c -> new Dto.CapturaDto(c.materiaClave, c.materiaNombre, c.tareaNombre, c.profesores,
                        c.fechaLimiteCaptura, c.entregasSinCalificar, c.diasDeRetraso, c.detectadaEn))
                .toList();
    }
}
