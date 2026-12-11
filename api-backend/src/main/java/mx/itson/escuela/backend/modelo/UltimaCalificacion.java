package mx.itson.escuela.backend.modelo;

import io.quarkus.hibernate.orm.panache.PanacheEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.time.Instant;

/**
 * Última calificación conocida de un alumno en una materia. Sirve para detectar cuándo baja:
 * se compara la que llega en cada sincronización contra la que está guardada aquí.
 */
@Entity
@Table(name = "ultima_calificacion")
public class UltimaCalificacion extends PanacheEntity {

    /** "idAlumno:claveMateria". Es única. */
    @Column(nullable = false, unique = true)
    public String clave;

    public double calificacion;

    public Instant actualizadaEn;

    public static String clave(long alumnoMoodleId, String materiaClave) {
        return alumnoMoodleId + ":" + materiaClave;
    }

    public static UltimaCalificacion buscar(long alumnoMoodleId, String materiaClave) {
        return find("clave", clave(alumnoMoodleId, materiaClave)).firstResult();
    }
}
