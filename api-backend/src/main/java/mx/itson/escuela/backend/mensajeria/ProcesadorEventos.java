package mx.itson.escuela.backend.mensajeria;

import com.fasterxml.jackson.databind.JsonNode;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.transaction.Transactional;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import mx.itson.escuela.backend.modelo.Alerta;
import mx.itson.escuela.backend.modelo.CapturaPendiente;
import mx.itson.escuela.backend.modelo.UltimaCalificacion;
import org.eclipse.microprofile.config.inject.ConfigProperty;

/** Lógica que se ejecuta por cada mensaje que llega de RabbitMQ. Cada método es una transacción. */
@ApplicationScoped
public class ProcesadorEventos {

    /** Calificación mínima aprobatoria (escala 0-100). */
    @ConfigProperty(name = "escuela.alertas.minimo-aprobatorio", defaultValue = "70")
    double minimoAprobatorio;

    /** Cuántos puntos debe bajar una calificación para avisar al tutor. */
    @ConfigProperty(name = "escuela.alertas.caida-minima", defaultValue = "5")
    double caidaMinima;

    /**
     * Compara la calificación que llegó contra la última conocida y decide si hay que alertar.
     * Es IDEMPOTENTE: si el mismo mensaje llega dos veces, la segunda vez no hay cambio y no hace nada.
     *
     * @return la alerta creada, o null si no hubo motivo de alerta
     */
    @Transactional
    public Alerta calificacion(JsonNode mensaje) {
        long alumnoId = mensaje.path("alumno").path("moodleId").asLong();
        String alumnoNombre = mensaje.path("alumno").path("nombre").asText("");
        String materiaClave = mensaje.path("materia").path("clave").asText("");
        String materiaNombre = mensaje.path("materia").path("nombre").asText(materiaClave);
        if (alumnoId <= 0 || materiaClave.isEmpty() || !mensaje.path("calificacion").isNumber()) {
            throw new IllegalArgumentException("Mensaje de calificación incompleto");
        }
        double nueva = mensaje.path("calificacion").asDouble();

        UltimaCalificacion ultima = UltimaCalificacion.buscar(alumnoId, materiaClave);
        Double anterior = ultima == null ? null : ultima.calificacion;
        if (anterior != null && Math.abs(anterior - nueva) < 0.05) {
            return null; // sin cambio
        }

        if (ultima == null) {
            ultima = new UltimaCalificacion();
            ultima.clave = UltimaCalificacion.clave(alumnoId, materiaClave);
        }
        ultima.calificacion = nueva;
        ultima.actualizadaEn = Instant.now();
        ultima.persist();

        boolean bajo = anterior != null && anterior - nueva >= caidaMinima;
        boolean reprueba = nueva < minimoAprobatorio;
        boolean yaReprobaba = anterior != null && anterior < minimoAprobatorio;

        String tipo;
        String texto;
        if (bajo) {
            tipo = Alerta.TIPO_BAJA;
            texto = "La calificación de " + alumnoNombre + " en " + materiaNombre + " bajó de "
                    + numero(anterior) + " a " + numero(nueva) + "."
                    + (reprueba ? " Está por debajo del mínimo aprobatorio (" + numero(minimoAprobatorio) + ")." : "");
        } else if (reprueba && !yaReprobaba) {
            tipo = Alerta.TIPO_REPROBATORIA;
            texto = alumnoNombre + " tiene " + numero(nueva) + " en " + materiaNombre
                    + ", por debajo del mínimo aprobatorio (" + numero(minimoAprobatorio) + ").";
        } else {
            return null; // subió, o cambió muy poco
        }

        Alerta alerta = new Alerta();
        alerta.alumnoMoodleId = alumnoId;
        alerta.alumnoNombre = alumnoNombre;
        alerta.materiaClave = materiaClave;
        alerta.materiaNombre = materiaNombre;
        alerta.calificacionAnterior = anterior;
        alerta.calificacion = nueva;
        alerta.tipo = tipo;
        alerta.mensaje = texto;
        alerta.creadaEn = Instant.now();
        alerta.leida = false;
        alerta.persist();
        return alerta;
    }

    /**
     * Reemplaza la lista de capturas pendientes con la del reporte recibido (es una fotografía completa).
     *
     * @return cuántas tareas quedaron registradas como pendientes
     */
    @Transactional
    public int capturas(JsonNode mensaje) {
        Instant generado = instante(mensaje.path("generadoEn"));
        List<CapturaPendiente> nuevas = new ArrayList<>();
        for (JsonNode p : mensaje.path("pendientes")) {
            CapturaPendiente c = new CapturaPendiente();
            c.materiaClave = p.path("materia").path("clave").asText("");
            c.materiaNombre = p.path("materia").path("nombre").asText("");
            c.tareaId = p.path("tareaId").asLong();
            c.tareaNombre = p.path("tarea").asText("");
            List<String> nombres = new ArrayList<>();
            for (JsonNode n : p.path("profesores")) {
                nombres.add(n.asText());
            }
            c.profesores = String.join(", ", nombres);
            c.fechaLimiteCaptura = instante(p.path("fechaLimiteCaptura"));
            c.entregasSinCalificar = p.path("entregasSinCalificar").asInt();
            c.diasDeRetraso = p.path("diasDeRetraso").asInt();
            c.detectadaEn = generado;
            nuevas.add(c);
        }
        CapturaPendiente.deleteAll();
        for (CapturaPendiente c : nuevas) {
            c.persist();
        }
        return nuevas.size();
    }

    private static Instant instante(JsonNode nodo) {
        if (nodo.isTextual()) {
            return Instant.parse(nodo.asText());
        }
        if (nodo.isNumber()) {
            return Instant.ofEpochSecond(nodo.asLong());
        }
        return Instant.now();
    }

    private static String numero(double valor) {
        return valor == Math.rint(valor) ? String.valueOf((long) valor) : String.format(Locale.ROOT, "%.1f", valor);
    }
}
