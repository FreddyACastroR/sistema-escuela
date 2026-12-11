package mx.itson.escuela.adaptador.sincronizacion;

import io.quarkus.scheduler.Scheduled;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import mx.itson.escuela.adaptador.mensajeria.PublicadorEventos;
import mx.itson.escuela.adaptador.mensajeria.Topologia;
import mx.itson.escuela.adaptador.moodle.Moodle;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.jboss.logging.Logger;

/**
 * Proceso PERIÓDICO del Adaptador de Sincronización de Calificaciones.
 *
 * En cada corrida:
 *   1. EXTRAE de Moodle (REST, síncrono) las calificaciones de todas las materias.
 *   2. PUBLICA cada calificación en RabbitMQ con la routing key "calificaciones".
 *      A partir de ahí el envío a Control Escolar es ASÍNCRONO: este proceso no espera a que
 *      Control Escolar las reciba ni necesita que esté encendido.
 *   3. Detecta las tareas con entregas que el profesor no calificó dentro del plazo y publica
 *      el reporte con la routing key "capturas".
 *
 * Si Moodle o RabbitMQ fallan, la corrida se marca como fallida y se vuelve a intentar completa
 * en el siguiente periodo. Repetir un envío no causa duplicados porque los consumidores son idempotentes.
 */
@ApplicationScoped
public class Sincronizador {

    private static final Logger LOG = Logger.getLogger(Sincronizador.class);
    private static final long SEGUNDOS_POR_DIA = 86_400L;

    @Inject
    Moodle moodle;

    @Inject
    PublicadorEventos publicador;

    /** Periodo escolar que se reporta a Control Escolar. */
    @ConfigProperty(name = "adaptador.periodo")
    String periodo;

    /** Plazo para calificar cuando la tarea no tiene "fecha límite de calificación" en Moodle. */
    @ConfigProperty(name = "adaptador.dias-para-calificar", defaultValue = "5")
    int diasParaCalificar;

    private final AtomicBoolean enCurso = new AtomicBoolean(false);
    private volatile Eventos.Resultado ultimo;

    /** Corrida automática cada "adaptador.intervalo" (por ejemplo 60s). La primera, 20 s después de arrancar. */
    @Scheduled(every = "{adaptador.intervalo}", delayed = "20s",
            concurrentExecution = Scheduled.ConcurrentExecution.SKIP)
    void corridaProgramada() {
        ejecutar("programada");
    }

    /** Ejecuta una corrida completa. Si ya hay una en curso regresa null. */
    public Eventos.Resultado ejecutar(String origen) {
        if (!enCurso.compareAndSet(false, true)) {
            return null;
        }
        Instant inicio = Instant.now();
        Eventos.Resultado resultado;
        try {
            List<Moodle.Curso> cursos = moodle.cursos();

            int publicadas = 0;
            for (Moodle.Curso curso : cursos) {
                Eventos.MateriaRef materia = new Eventos.MateriaRef(curso.id(), curso.clave(), curso.nombre());
                for (Moodle.Boleta boleta : moodle.boletasDeCurso(curso.id())) {
                    if (boleta.promedio() == null) {
                        continue; // el alumno aún no tiene ninguna calificación en la materia
                    }
                    Eventos.AlumnoRef alumno = new Eventos.AlumnoRef(
                            boleta.alumnoId(), boleta.matricula(), boleta.alumnoNombre());
                    publicador.publicar(Topologia.RK_CALIFICACIONES, new Eventos.CalificacionExtraida(
                            UUID.randomUUID().toString(), periodo, inicio, alumno, materia, boleta.promedio()));
                    publicadas++;
                }
            }

            List<Eventos.CapturaPendiente> pendientes = capturasPendientes(cursos, inicio);
            publicador.publicar(Topologia.RK_CAPTURAS,
                    new Eventos.ReporteCapturas(UUID.randomUUID().toString(), inicio, pendientes));

            publicador.esperarConfirmacion();

            resultado = new Eventos.Resultado(origen, inicio, duracion(inicio), true, cursos.size(),
                    publicadas, pendientes.size(), null);
            LOG.infof("Sincronización %s: %d materia(s), %d calificación(es) publicadas, %d tarea(s) sin calificar a tiempo (%d ms)",
                    origen, cursos.size(), publicadas, pendientes.size(), resultado.duracionMs());
        } catch (Exception e) {
            String detalle = e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
            resultado = new Eventos.Resultado(origen, inicio, duracion(inicio), false, 0, 0, 0, detalle);
            LOG.warnf("Sincronización %s FALLIDA: %s. Se reintentará en la siguiente corrida.", origen, detalle);
        } finally {
            enCurso.set(false);
        }
        ultimo = resultado;
        return resultado;
    }

    public Eventos.Resultado ultimoResultado() {
        return ultimo;
    }

    /**
     * Tareas cuyo plazo de calificación ya venció y que todavía tienen entregas sin calificar.
     * El plazo es la "fecha límite de calificación" de la tarea en Moodle; si el profesor no la definió,
     * se toma la fecha de entrega más {@code adaptador.dias-para-calificar} días.
     */
    private List<Eventos.CapturaPendiente> capturasPendientes(List<Moodle.Curso> cursos, Instant ahora) {
        Map<Long, Moodle.Curso> cursoPorId = new HashMap<>();
        for (Moodle.Curso curso : cursos) {
            cursoPorId.put(curso.id(), curso);
        }
        long ahoraSegundos = ahora.getEpochSecond();

        List<Moodle.Tarea> vencidas = new ArrayList<>();
        for (Moodle.Tarea tarea : moodle.tareasDeCursos(cursoPorId.keySet())) {
            long limite = limiteDeCaptura(tarea);
            if (limite > 0 && limite < ahoraSegundos) {
                vencidas.add(tarea);
            }
        }

        Map<Long, Integer> sinCalificarPorTarea = new HashMap<>();
        for (Moodle.Entrega entrega : moodle.entregas(vencidas.stream().map(Moodle.Tarea::id).toList())) {
            if (entrega.entregada() && !entrega.calificada()) {
                sinCalificarPorTarea.merge(entrega.tareaId(), 1, Integer::sum);
            }
        }

        List<Eventos.CapturaPendiente> pendientes = new ArrayList<>();
        Map<Long, List<String>> profesoresPorCurso = new HashMap<>();
        for (Moodle.Tarea tarea : vencidas) {
            int sinCalificar = sinCalificarPorTarea.getOrDefault(tarea.id(), 0);
            Moodle.Curso curso = cursoPorId.get(tarea.cursoId());
            if (sinCalificar == 0 || curso == null) {
                continue;
            }
            List<String> profesores = profesoresPorCurso.computeIfAbsent(curso.id(),
                    id -> moodle.profesoresDeCurso(id).stream().map(Moodle.Usuario::nombre).toList());
            long limite = limiteDeCaptura(tarea);
            pendientes.add(new Eventos.CapturaPendiente(
                    new Eventos.MateriaRef(curso.id(), curso.clave(), curso.nombre()),
                    tarea.id(),
                    tarea.nombre(),
                    profesores,
                    Instant.ofEpochSecond(limite),
                    sinCalificar,
                    (int) ((ahoraSegundos - limite) / SEGUNDOS_POR_DIA)));
        }
        return pendientes;
    }

    private long limiteDeCaptura(Moodle.Tarea tarea) {
        if (tarea.fechaLimiteCaptura() > 0) {
            return tarea.fechaLimiteCaptura();
        }
        if (tarea.fechaLimite() > 0) {
            return tarea.fechaLimite() + diasParaCalificar * SEGUNDOS_POR_DIA;
        }
        return 0; // tarea sin fechas: no hay plazo que vigilar
    }

    private static long duracion(Instant inicio) {
        return Duration.between(inicio, Instant.now()).toMillis();
    }
}
