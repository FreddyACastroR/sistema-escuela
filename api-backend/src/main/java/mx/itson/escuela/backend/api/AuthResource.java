package mx.itson.escuela.backend.api;

import io.quarkus.elytron.security.common.BcryptUtil;
import io.smallrye.jwt.build.Jwt;
import io.vertx.core.http.HttpServerRequest;
import jakarta.annotation.security.PermitAll;
import jakarta.inject.Inject;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.MediaType;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.Set;
import mx.itson.escuela.backend.modelo.Tutor;
import mx.itson.escuela.backend.seguridad.LimiteIntentos;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.jboss.logging.Logger;

/**
 * Inicio de sesión. Si el correo y la contraseña son correctos entrega un token JWT firmado
 * (RS256) que la app manda en cada petición en el encabezado Authorization: Bearer ...
 *
 * Los intentos fallidos están limitados (ver {@link LimiteIntentos}).
 */
@Path("/api/auth")
@Produces(MediaType.APPLICATION_JSON)
@Consumes(MediaType.APPLICATION_JSON)
public class AuthResource {

    private static final Logger LOG = Logger.getLogger(AuthResource.class);

    /**
     * Hash que se compara cuando el correo no existe: así la respuesta tarda lo mismo exista o no
     * la cuenta, y el tiempo de respuesta no revela qué correos están registrados.
     */
    private static final String HASH_SENUELO = BcryptUtil.bcryptHash("cuenta-inexistente");

    @ConfigProperty(name = "mp.jwt.verify.issuer")
    String emisor;

    @ConfigProperty(name = "escuela.jwt.horas", defaultValue = "8")
    long horas;

    @Inject
    LimiteIntentos limite;

    @POST
    @Path("/login")
    @PermitAll
    public Dto.SesionDto login(Dto.Credenciales credenciales, @Context HttpServerRequest peticion) {
        if (credenciales == null || esVacio(credenciales.correo()) || esVacio(credenciales.clave())) {
            throw new ErrorApi(400, "Escribe tu correo y tu contraseña.");
        }
        String correo = credenciales.correo().trim().toLowerCase(Locale.ROOT);
        String origen = origen(peticion);

        long espera = limite.segundosBloqueado(correo, origen);
        if (espera > 0) {
            LOG.warnf("Inicio de sesión rechazado para %s desde %s: bloqueado %d s más", correo, origen, espera);
            throw demasiadosIntentos(espera);
        }

        Tutor tutor = Tutor.porCorreo(correo);

        // Mismo mensaje si no existe el correo o si la contraseña es incorrecta:
        // así no se revela qué correos están registrados.
        boolean claveCorrecta = BcryptUtil.matches(credenciales.clave(), tutor != null ? tutor.claveHash : HASH_SENUELO);
        if (tutor == null || !claveCorrecta) {
            long bloqueo = limite.registrarFallo(correo, origen);
            LOG.warnf("Intento de inicio de sesión fallido para %s desde %s", correo, origen);
            if (bloqueo > 0) {
                LOG.warnf("Se alcanzaron %d intentos fallidos para %s: bloqueado %d s", limite.maxIntentos(), correo, bloqueo);
                throw demasiadosIntentos(bloqueo);
            }
            throw new ErrorApi(401, "Correo o contraseña incorrectos.");
        }
        limite.registrarExito(correo, origen);

        Duration vigencia = Duration.ofHours(horas);
        String token = Jwt.issuer(emisor)
                .upn(tutor.correo)
                .subject(String.valueOf(tutor.id))
                .groups(Set.of(tutor.rol))
                .claim("nombre", tutor.nombre)
                .expiresIn(vigencia)
                .sign();

        return new Dto.SesionDto(token, tutor.nombre, tutor.rol, Instant.now().plus(vigencia));
    }

    private static ErrorApi demasiadosIntentos(long segundos) {
        long minutos = Math.max(1, (segundos + 59) / 60);
        return new ErrorApi(429, "Demasiados intentos fallidos. Espera " + minutos
                + (minutos == 1 ? " minuto" : " minutos") + " antes de volver a intentar.", segundos);
    }

    /**
     * Dirección de quien intenta entrar. La app llega a través de nginx, que la anota en
     * X-Forwarded-For; el Backend no es alcanzable desde fuera sin pasar por él.
     */
    private static String origen(HttpServerRequest peticion) {
        String reenviada = peticion.getHeader("X-Forwarded-For");
        if (reenviada != null && !reenviada.isBlank()) {
            return reenviada.split(",")[0].trim();
        }
        return peticion.remoteAddress() != null ? peticion.remoteAddress().host() : "desconocido";
    }

    private static boolean esVacio(String texto) {
        return texto == null || texto.isBlank();
    }
}
