package mx.itson.escuela.adaptador.moodle;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Produces;
import jakarta.inject.Singleton;
import org.eclipse.microprofile.config.inject.ConfigProperty;

/** Crea el objeto {@link Moodle} con la URL y el token de la configuración. */
@ApplicationScoped
public class MoodleProductor {

    @ConfigProperty(name = "moodle.url")
    String url;

    @ConfigProperty(name = "moodle.token")
    String token;

    @Produces
    @Singleton
    public Moodle moodle() {
        return new Moodle(url, token);
    }
}
