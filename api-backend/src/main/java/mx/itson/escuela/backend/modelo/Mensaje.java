package mx.itson.escuela.backend.modelo;

import io.quarkus.hibernate.orm.panache.PanacheEntity;
import io.quarkus.panache.common.Sort;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.List;

/** Mensaje que un tutor envió a un profesor. El profesor lo recibe en su bandeja de Moodle. */
@Entity
@Table(name = "mensaje")
public class Mensaje extends PanacheEntity {

    public Long tutorId;

    public Long alumnoMoodleId;

    public String alumnoNombre;

    public Long materiaId;

    public String materiaNombre;

    public Long profesorMoodleId;

    public String profesorNombre;

    @Column(length = 2000)
    public String texto;

    public Instant enviadoEn;

    /** Id del mensaje dentro de Moodle (comprobante de entrega). */
    public Long moodleMensajeId;

    public static List<Mensaje> deTutor(long tutorId) {
        return list("tutorId", Sort.by("enviadoEn").descending(), tutorId);
    }
}
