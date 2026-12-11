package mx.itson.escuela.backend.modelo;

import io.quarkus.hibernate.orm.panache.PanacheEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.util.List;

/**
 * Relación tutor - alumno. El alumno vive en Moodle; aquí solo se guarda con qué usuario de
 * Moodle se relaciona el tutor. El id, el nombre y la matrícula se copian de Moodle la primera
 * vez que se consultan.
 */
@Entity
@Table(name = "hijo")
public class Hijo extends PanacheEntity {

    @ManyToOne(optional = false)
    public Tutor tutor;

    /** Nombre de usuario del alumno en Moodle (por ejemplo ana.lopez). */
    @Column(nullable = false)
    public String moodleUsername;

    /** Id del alumno en Moodle. Null hasta que se consulta por primera vez. */
    public Long moodleId;

    public String nombre;

    public String matricula;

    public static List<Hijo> deTutor(long tutorId) {
        return list("tutor.id", tutorId);
    }
}
