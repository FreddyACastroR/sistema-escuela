package mx.itson.escuela.backend.servicios;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import java.util.ArrayList;
import java.util.List;
import mx.itson.escuela.backend.api.ErrorApi;
import mx.itson.escuela.backend.modelo.Hijo;
import mx.itson.escuela.backend.moodle.Moodle;
import org.jboss.logging.Logger;

/** Hijos de un tutor y verificación de que un alumno realmente es su hijo. */
@ApplicationScoped
public class HijoServicio {

    private static final Logger LOG = Logger.getLogger(HijoServicio.class);

    @Inject
    Moodle moodle;

    /**
     * Hijos del tutor, con sus datos de Moodle. La primera vez que se consulta un hijo se busca en
     * Moodle por su nombre de usuario y se guardan su id, nombre y matrícula.
     */
    @Transactional
    public List<Hijo> hijosDe(long tutorId) {
        List<Hijo> listos = new ArrayList<>();
        for (Hijo hijo : Hijo.deTutor(tutorId)) {
            if (hijo.moodleId == null) {
                Moodle.Usuario usuario = moodle.usuarioPorUsername(hijo.moodleUsername);
                if (usuario == null) {
                    LOG.warnf("El alumno '%s' no existe en Moodle; se omite", hijo.moodleUsername);
                    continue;
                }
                hijo.moodleId = usuario.id();
                hijo.nombre = usuario.nombre();
                hijo.matricula = usuario.matricula();
            }
            listos.add(hijo);
        }
        return listos;
    }

    /**
     * AUTORIZACIÓN: regresa el hijo solo si pertenece al tutor. Si un tutor pide datos de un alumno
     * que no es su hijo, la respuesta es 403 aunque el alumno exista.
     */
    @Transactional
    public Hijo exigirHijo(long tutorId, long alumnoMoodleId) {
        for (Hijo hijo : hijosDe(tutorId)) {
            if (hijo.moodleId == alumnoMoodleId) {
                return hijo;
            }
        }
        throw new ErrorApi(403, "No tienes acceso a la información de este alumno.");
    }
}
