package mx.itson.escuela.backend.modelo;

import io.quarkus.hibernate.orm.panache.PanacheEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.List;

/** Constancia de que un tutor avaló la entrega de una tarea de su hijo. */
@Entity
@Table(name = "aval")
public class Aval extends PanacheEntity {

    /** "idAlumno:idTarea". Es única: una tarea se avala una sola vez por alumno. */
    @Column(nullable = false, unique = true)
    public String clave;

    public Long tutorId;

    public String tutorNombre;

    public Long alumnoMoodleId;

    public Long tareaId;

    /** Id de la entrega en Moodle que se avaló. */
    public Long entregaId;

    public Instant fecha;

    /** true si además se dejó el comentario en la entrega dentro de Moodle. */
    public boolean registradoEnMoodle;

    public static String clave(long alumnoMoodleId, long tareaId) {
        return alumnoMoodleId + ":" + tareaId;
    }

    public static Aval buscar(long alumnoMoodleId, long tareaId) {
        return find("clave", clave(alumnoMoodleId, tareaId)).firstResult();
    }

    public static List<Aval> deAlumno(long alumnoMoodleId) {
        return list("alumnoMoodleId", alumnoMoodleId);
    }
}
