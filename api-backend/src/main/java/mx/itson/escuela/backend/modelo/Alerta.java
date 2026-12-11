package mx.itson.escuela.backend.modelo;

import io.quarkus.hibernate.orm.panache.PanacheEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.Collection;
import java.util.List;

/** Alerta de bajo rendimiento de un alumno en una materia. */
@Entity
@Table(name = "alerta")
public class Alerta extends PanacheEntity {

    /** La calificación bajó respecto a la última conocida. */
    public static final String TIPO_BAJA = "BAJA";
    /** La calificación quedó por debajo del mínimo aprobatorio. */
    public static final String TIPO_REPROBATORIA = "REPROBATORIA";

    public Long alumnoMoodleId;

    public String alumnoNombre;

    public String materiaClave;

    public String materiaNombre;

    /** Calificación anterior (0-100). Null si es la primera vez que se conoce la calificación. */
    public Double calificacionAnterior;

    public double calificacion;

    public String tipo;

    @Column(length = 500)
    public String mensaje;

    public Instant creadaEn;

    public boolean leida;

    public static List<Alerta> deAlumnos(Collection<Long> alumnoIds) {
        if (alumnoIds.isEmpty()) {
            return List.of();
        }
        return find("alumnoMoodleId in ?1 order by creadaEn desc", alumnoIds).page(0, 50).list();
    }
}
