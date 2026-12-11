package mx.itson.escuela.backend.modelo;

import io.quarkus.hibernate.orm.panache.PanacheEntity;
import io.quarkus.panache.common.Sort;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.List;

/**
 * Tarea con entregas que el profesor no calificó dentro del plazo.
 * La tabla es una fotografía: se reemplaza completa con cada reporte que manda el Adaptador.
 */
@Entity
@Table(name = "captura_pendiente")
public class CapturaPendiente extends PanacheEntity {

    public String materiaClave;

    public String materiaNombre;

    public Long tareaId;

    public String tareaNombre;

    /** Nombres de los profesores de la materia, separados por coma. */
    public String profesores;

    public Instant fechaLimiteCaptura;

    public int entregasSinCalificar;

    public int diasDeRetraso;

    public Instant detectadaEn;

    public static List<CapturaPendiente> todas() {
        return listAll(Sort.by("diasDeRetraso").descending().and("materiaClave"));
    }
}
