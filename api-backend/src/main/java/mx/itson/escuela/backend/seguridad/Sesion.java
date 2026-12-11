package mx.itson.escuela.backend.seguridad;

import jakarta.enterprise.context.RequestScoped;
import jakarta.inject.Inject;
import org.eclipse.microprofile.jwt.JsonWebToken;

/**
 * Datos de quien hace la petición, tomados del token JWT ya verificado por Quarkus.
 * El id del tutor NUNCA se toma de la URL ni del cuerpo: siempre del token.
 */
@RequestScoped
public class Sesion {

    @Inject
    JsonWebToken jwt;

    public long tutorId() {
        return Long.parseLong(jwt.getSubject());
    }

    public String nombre() {
        Object nombre = jwt.getClaim("nombre");
        return nombre != null ? nombre.toString() : jwt.getName();
    }
}
