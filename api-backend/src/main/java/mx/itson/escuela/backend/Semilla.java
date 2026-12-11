package mx.itson.escuela.backend;

import io.quarkus.elytron.security.common.BcryptUtil;
import io.quarkus.runtime.StartupEvent;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import jakarta.transaction.Transactional;
import mx.itson.escuela.backend.modelo.Hijo;
import mx.itson.escuela.backend.modelo.Tutor;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.jboss.logging.Logger;

/**
 * Cuentas de demostración. Se crean una sola vez, al arrancar con la base de datos vacía.
 * La contraseña sale de la configuración (TUTOR_DEMO_PASSWORD) y se guarda cifrada con BCrypt.
 *
 * Los "moodleUsername" deben existir en Moodle (los crea moodle/init/10-aprovisionar.php).
 */
@ApplicationScoped
public class Semilla {

    private static final Logger LOG = Logger.getLogger(Semilla.class);

    @ConfigProperty(name = "escuela.demo.clave")
    String claveDemo;

    @Transactional
    void alIniciar(@Observes StartupEvent ev) {
        if (Tutor.count() > 0) {
            return;
        }
        String hash = BcryptUtil.bcryptHash(claveDemo);

        Tutor maria = tutor("María Torres Aguilar", "maria.torres@correo.test", hash, Tutor.ROL_TUTOR);
        hijo(maria, "ana.lopez");
        hijo(maria, "luis.lopez");

        Tutor jorge = tutor("Jorge Ramírez Soto", "jorge.ramirez@correo.test", hash, Tutor.ROL_TUTOR);
        hijo(jorge, "sofia.ramirez");

        Tutor patricia = tutor("Patricia Cruz Medina", "patricia.cruz@correo.test", hash, Tutor.ROL_TUTOR);
        hijo(patricia, "diego.herrera");

        tutor("Dirección Escolar", "direccion@escuela.test", hash, Tutor.ROL_DIRECCION);

        LOG.info("Cuentas de demostración creadas: 3 tutores y 1 cuenta de dirección.");
    }

    private static Tutor tutor(String nombre, String correo, String hash, String rol) {
        Tutor tutor = new Tutor();
        tutor.nombre = nombre;
        tutor.correo = correo;
        tutor.claveHash = hash;
        tutor.rol = rol;
        tutor.persist();
        return tutor;
    }

    private static void hijo(Tutor tutor, String moodleUsername) {
        Hijo hijo = new Hijo();
        hijo.tutor = tutor;
        hijo.moodleUsername = moodleUsername;
        hijo.persist();
    }
}
