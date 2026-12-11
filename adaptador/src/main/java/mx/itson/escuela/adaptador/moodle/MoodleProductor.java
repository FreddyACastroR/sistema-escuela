package mx.itson.escuela.adaptador.moodle;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Produces;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import mx.itson.escuela.adaptador.seguridad.CanalSeguro;
import org.eclipse.microprofile.config.inject.ConfigProperty;

/** Crea el objeto {@link Moodle} con la URL y el token de la configuración, sobre un canal HTTPS verificado. */
@ApplicationScoped
public class MoodleProductor {

    @ConfigProperty(name = "moodle.url")
    String url;

    @ConfigProperty(name = "moodle.token")
    String token;

    @Inject
    CanalSeguro canalSeguro;

    @Produces
    @Singleton
    public Moodle moodle() {
        return new Moodle(CanalSeguro.exigirHttps("moodle.url", url), token, canalSeguro.contexto());
    }
}
