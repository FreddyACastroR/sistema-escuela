package mx.itson.escuela.backend.api;

import java.time.Instant;
import java.util.List;

/**
 * Objetos que viajan en JSON entre la app del tutor y el API Backend.
 * Son el CONTRATO del API (ver docs/contratos.md).
 */
public final class Dto {

    private Dto() {
    }

    // ---- Sesión ----
    public record Credenciales(String correo, String clave) {
    }

    public record SesionDto(String token, String nombre, String rol, Instant expiraEn) {
    }

    // ---- Hijos y progreso ----
    public record HijoDto(long id, String nombre, String matricula) {
    }

    public record ProfesorDto(long id, String nombre) {
    }

    public record AvalDto(Instant fecha, String tutor) {
    }

    /**
     * @param calificacion puntos obtenidos, o null si el profesor aún no califica
     * @param aval         null si la tarea no ha sido avalada
     */
    public record TareaDto(long id, String nombre, Instant fechaLimite, boolean entregada, Instant fechaEntrega,
            Double calificacion, double puntosMaximos, boolean requiereAval, AvalDto aval) {
    }

    /** @param promedio calificación de la materia en escala 0-100, o null si aún no hay calificaciones */
    public record MateriaDto(long id, String clave, String nombre, Double promedio,
            List<ProfesorDto> profesores, List<TareaDto> tareas) {
    }

    public record ProgresoDto(HijoDto alumno, List<MateriaDto> materias, Instant consultadoEn) {
    }

    // ---- Mensajes ----
    public record NuevoMensaje(Long alumnoId, Long materiaId, Long profesorId, String texto) {
    }

    public record MensajeDto(long id, String alumno, String materia, String profesor, String texto, Instant enviadoEn) {
    }

    // ---- Alertas ----
    public record AlertaDto(long id, long alumnoId, String alumno, String materia, Double calificacionAnterior,
            double calificacion, String tipo, String mensaje, Instant creadaEn, boolean leida) {
    }

    /** Evento del canal en tiempo real. tipo = "alerta" (con datos) o "latido" (solo mantiene viva la conexión). */
    public record EventoDto(String tipo, AlertaDto alerta) {
    }

    // ---- Dirección ----
    public record CapturaDto(String materiaClave, String materia, String tarea, String profesores,
            Instant fechaLimiteCaptura, int entregasSinCalificar, int diasDeRetraso, Instant detectadaEn) {
    }

    // ---- Errores ----
    public record ErrorDto(String error) {
    }
}
