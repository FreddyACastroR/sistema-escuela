package mx.itson.escuela.backend.api;

import io.quarkus.elytron.security.common.BcryptUtil;
import io.smallrye.jwt.build.Jwt;
import jakarta.annotation.security.PermitAll;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.Set;
import mx.itson.escuela.backend.modelo.Tutor;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.jboss.logging.Logger;

/**
 * Inicio de sesión. Si el correo y la contraseña son correctos entrega un token JWT firmado
 * (RS256) que la app manda en cada petición en el encabezado Authorization: Bearer ...
 */
@Path("/api/auth")
@Produces(MediaType.APPLICATION_JSON)
@Consumes(MediaType.APPLICATION_JSON)
public class AuthResource {

    private static final Logger LOG = Logger.getLogger(AuthResource.class);

    @ConfigProperty(name = "mp.jwt.verify.issuer")
    String emisor;

    @ConfigProperty(name = "escuela.jwt.horas", defaultValue = "8")
    long horas;

    @POST
    @Path("/login")
    @PermitAll
    public Dto.SesionDto login(Dto.Credenciales credenciales) {
        if (credenciales == null || esVacio(credenciales.correo()) || esVacio(credenciales.clave())) {
            throw new ErrorApi(400, "Escribe tu correo y tu contraseña.");
        }
        String correo = credenciales.correo().trim().toLowerCase(Locale.ROOT);
        Tutor tutor = Tutor.porCorreo(correo);

        // Mismo mensaje si no existe el correo o si la contraseña es incorrecta:
        // así no se revela qué correos están registrados.
        if (tutor == null || !BcryptUtil.matches(credenciales.clave(), tutor.claveHash)) {
            LOG.warnf("Intento de inicio de sesión fallido para %s", correo);
            throw new ErrorApi(401, "Correo o contraseña incorrectos.");
        }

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

    private static boolean esVacio(String texto) {
        return texto == null || texto.isBlank();
    }
}
