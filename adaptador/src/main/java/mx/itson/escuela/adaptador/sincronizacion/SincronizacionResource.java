package mx.itson.escuela.adaptador.sincronizacion;

import jakarta.inject.Inject;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.HeaderParam;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.LinkedHashMap;
import java.util.Map;
import mx.itson.escuela.adaptador.mensajeria.EntregadorControlEscolar;
import org.eclipse.microprofile.config.inject.ConfigProperty;

/**
 * Operación del Adaptador: consultar su estado y lanzar una sincronización sin esperar al
 * siguiente periodo (útil para la demostración). No lo usa la app de tutores.
 */
@Path("/api/sincronizacion")
@Produces(MediaType.APPLICATION_JSON)
public class SincronizacionResource {

    @Inject
    Sincronizador sincronizador;

    @Inject
    EntregadorControlEscolar entregador;

    @ConfigProperty(name = "adaptador.api-key")
    String apiKey;

    @ConfigProperty(name = "adaptador.intervalo")
    String intervalo;

    @GET
    @Path("/estado")
    public Map<String, Object> estado() {
        Map<String, Object> estado = new LinkedHashMap<>();
        estado.put("intervalo", intervalo);
        estado.put("ultimaCorrida", sincronizador.ultimoResultado());
        estado.put("entregadorConectado", entregador.conectado());
        estado.put("entregadasAControlEscolar", entregador.entregadas());
        estado.put("reintentosPorControlEscolarNoDisponible", entregador.reintentos());
        estado.put("mensajesDescartados", entregador.rechazadas());
        return estado;
    }

    /** Requiere la llave del Adaptador en el encabezado X-API-Key. */
    @POST
    @Path("/ejecutar")
    public Response ejecutar(@HeaderParam("X-API-Key") String llave) {
        if (llave == null || !MessageDigest.isEqual(
                llave.getBytes(StandardCharsets.UTF_8), apiKey.getBytes(StandardCharsets.UTF_8))) {
            return Response.status(Response.Status.UNAUTHORIZED)
                    .entity(Map.of("error", "Falta la llave del Adaptador o es incorrecta."))
                    .build();
        }
        Eventos.Resultado resultado = sincronizador.ejecutar("manual");
        if (resultado == null) {
            return Response.status(Response.Status.CONFLICT)
                    .entity(Map.of("error", "Ya hay una sincronización en curso."))
                    .build();
        }
        return Response.ok(resultado).build();
    }
}
