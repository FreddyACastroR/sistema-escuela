package mx.itson.escuela.controlescolar;

import jakarta.transaction.Transactional;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.HeaderParam;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.jboss.logging.Logger;

/**
 * SIMULACIÓN del sistema de Control Escolar (sistema externo que ya existía en la escuela).
 *
 * Solo implementa lo necesario para la prueba de concepto: su interfaz para recibir calificaciones.
 * Tiene su propio formato (matrícula, clave de materia, escala 0 a 10) y su propia base de datos;
 * no conoce a Moodle ni al Adaptador.
 */
@Path("/api/calificaciones")
@Produces(MediaType.APPLICATION_JSON)
@Consumes(MediaType.APPLICATION_JSON)
public class CalificacionesResource {

    private static final Logger LOG = Logger.getLogger(CalificacionesResource.class);

    /** Lo que Control Escolar espera recibir. */
    public record Registro(String matricula, String alumno, String claveMateria, String materia,
            String periodo, BigDecimal calificacion) {
    }

    @ConfigProperty(name = "control-escolar.api-key")
    String apiKey;

    /**
     * Registra o actualiza una calificación. Es IDEMPOTENTE: recibir dos veces la misma calificación
     * no crea duplicados (responde SIN_CAMBIOS).
     */
    @POST
    @Transactional
    public Response registrar(@HeaderParam("X-API-Key") String llave, Registro registro) {
        if (llave == null || !MessageDigest.isEqual(
                llave.getBytes(StandardCharsets.UTF_8), apiKey.getBytes(StandardCharsets.UTF_8))) {
            return error(Response.Status.UNAUTHORIZED, "Llave de API ausente o incorrecta.");
        }
        if (registro == null || vacio(registro.matricula()) || vacio(registro.claveMateria())
                || vacio(registro.periodo()) || registro.calificacion() == null) {
            return error(Response.Status.BAD_REQUEST, "Faltan datos: matricula, claveMateria, periodo y calificacion son obligatorios.");
        }
        if (registro.calificacion().compareTo(BigDecimal.ZERO) < 0 || registro.calificacion().compareTo(BigDecimal.TEN) > 0) {
            return error(Response.Status.BAD_REQUEST, "La calificación debe estar entre 0 y 10.");
        }

        Instant ahora = Instant.now();
        Calificacion existente = Calificacion.buscar(registro.matricula(), registro.claveMateria(), registro.periodo());

        if (existente == null) {
            Calificacion nueva = new Calificacion();
            nueva.llave = Calificacion.llave(registro.matricula(), registro.claveMateria(), registro.periodo());
            nueva.matricula = registro.matricula();
            nueva.alumno = registro.alumno();
            nueva.claveMateria = registro.claveMateria();
            nueva.materia = registro.materia();
            nueva.periodo = registro.periodo();
            nueva.calificacion = registro.calificacion();
            nueva.registradaEn = ahora;
            nueva.actualizadaEn = ahora;
            nueva.vecesRecibida = 1;
            nueva.persist();
            LOG.infof("REGISTRADA   %s %s %s = %s", nueva.matricula, nueva.claveMateria, nueva.periodo, nueva.calificacion);
            return Response.status(Response.Status.CREATED).entity(Map.of("estado", "REGISTRADA")).build();
        }

        existente.vecesRecibida++;
        if (existente.calificacion.compareTo(registro.calificacion()) == 0) {
            return Response.ok(Map.of("estado", "SIN_CAMBIOS")).build();
        }
        LOG.infof("ACTUALIZADA  %s %s %s: %s -> %s", existente.matricula, existente.claveMateria, existente.periodo,
                existente.calificacion, registro.calificacion());
        existente.calificacion = registro.calificacion();
        existente.alumno = registro.alumno();
        existente.materia = registro.materia();
        existente.actualizadaEn = ahora;
        return Response.ok(Map.of("estado", "ACTUALIZADA")).build();
    }

    /** Consulta de lo registrado (la usa la pantalla de Control Escolar para la demostración). */
    @GET
    public List<Calificacion> todas() {
        return Calificacion.todas();
    }

    private static boolean vacio(String texto) {
        return texto == null || texto.isBlank();
    }

    private static Response error(Response.Status estado, String mensaje) {
        return Response.status(estado).entity(Map.of("error", mensaje)).build();
    }
}
