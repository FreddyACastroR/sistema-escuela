package mx.itson.escuela.backend.servicios;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import mx.itson.escuela.backend.api.ErrorApi;
import mx.itson.escuela.backend.modelo.Aval;
import mx.itson.escuela.backend.modelo.Hijo;
import mx.itson.escuela.backend.moodle.Moodle;
import mx.itson.escuela.backend.moodle.MoodleException;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.jboss.logging.Logger;

/** Registra el aval de un tutor sobre la entrega de una tarea de su hijo. */
@ApplicationScoped
public class AvalServicio {

    private static final Logger LOG = Logger.getLogger(AvalServicio.class);

    @Inject
    Moodle moodle;

    @ConfigProperty(name = "escuela.zona-horaria", defaultValue = "America/Mazatlan")
    String zonaHoraria;

    /**
     * Reglas:
     *  - la tarea debe ser de una materia del alumno y estar marcada para aval (#aval-tutor);
     *  - el alumno ya debe haberla entregado en Moodle;
     *  - solo se avala una vez.
     * El aval se guarda en la BD del Backend y, además, se deja constancia en Moodle como comentario
     * en la entrega, para que el profesor lo vea sin salir de Moodle.
     */
    @Transactional
    public Aval avalar(Hijo hijo, long tareaId, long tutorId, String tutorNombre) {
        long alumnoId = hijo.moodleId;

        List<Long> cursoIds = moodle.cursosDeUsuario(alumnoId).stream().map(Moodle.Curso::id).toList();
        Moodle.Tarea tarea = moodle.tareasDeCursos(cursoIds).stream()
                .filter(t -> t.id() == tareaId)
                .findFirst()
                .orElseThrow(() -> new ErrorApi(404, "La tarea no existe en las materias del alumno."));

        if (!tarea.requiereAval()) {
            throw new ErrorApi(409, "Esta tarea no requiere el aval del tutor.");
        }

        Moodle.Entrega entrega = moodle.entregas(List.of(tareaId)).stream()
                .filter(e -> e.alumnoId() == alumnoId && e.entregada())
                .findFirst()
                .orElseThrow(() -> new ErrorApi(409, "El alumno todavía no entrega esta tarea en Moodle."));

        if (Aval.buscar(alumnoId, tareaId) != null) {
            throw new ErrorApi(409, "Esta tarea ya fue avalada.");
        }

        Aval aval = new Aval();
        aval.clave = Aval.clave(alumnoId, tareaId);
        aval.tutorId = tutorId;
        aval.tutorNombre = tutorNombre;
        aval.alumnoMoodleId = alumnoId;
        aval.tareaId = tareaId;
        aval.entregaId = entrega.id();
        aval.fecha = Instant.now();

        try {
            String cuando = DateTimeFormatter.ofPattern("d 'de' MMMM 'de' yyyy, HH:mm", Locale.forLanguageTag("es-MX"))
                    .withZone(ZoneId.of(zonaHoraria))
                    .format(aval.fecha);
            moodle.comentarEntrega(tarea.cmid(), entrega.id(),
                    "Entrega avalada por el tutor " + tutorNombre + " el " + cuando + " (App Escolar).");
            aval.registradoEnMoodle = true;
        } catch (MoodleException e) {
            // El aval es válido aunque no se pueda dejar el comentario: queda guardado en el Backend.
            LOG.warnf("No se pudo dejar la constancia del aval en Moodle: %s", e.getMessage());
        }

        aval.persist();
        return aval;
    }
}
