package mx.itson.escuela.adaptador.sincronizacion;

import java.time.Instant;
import java.util.List;

/**
 * Mensajes que el Adaptador publica en RabbitMQ (se envían como JSON).
 * Son el CONTRATO entre el Adaptador y quienes consumen las colas (ver docs/contratos.md).
 */
public final class Eventos {

    private Eventos() {
    }

    public record AlumnoRef(long moodleId, String matricula, String nombre) {
    }

    public record MateriaRef(long moodleId, String clave, String nombre) {
    }

    /**
     * Routing key "calificaciones": calificación de un alumno en una materia al momento de la extracción.
     *
     * @param calificacion escala de Moodle, 0 a 100
     */
    public record CalificacionExtraida(String id, String periodo, Instant extraidaEn, AlumnoRef alumno,
            MateriaRef materia, double calificacion) {
    }

    /** Tarea con entregas que no fueron calificadas dentro del plazo. */
    public record CapturaPendiente(MateriaRef materia, long tareaId, String tarea, List<String> profesores,
            Instant fechaLimiteCaptura, int entregasSinCalificar, int diasDeRetraso) {
    }

    /** Routing key "capturas": fotografía completa de las capturas pendientes en este momento. */
    public record ReporteCapturas(String id, Instant generadoEn, List<CapturaPendiente> pendientes) {
    }

    /** Resumen de una corrida de sincronización. */
    public record Resultado(String origen, Instant inicio, long duracionMs, boolean exito, int materias,
            int calificacionesPublicadas, int capturasPendientes, String error) {
    }
}
