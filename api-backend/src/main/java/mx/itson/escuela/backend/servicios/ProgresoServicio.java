package mx.itson.escuela.backend.servicios;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import mx.itson.escuela.backend.api.Dto;
import mx.itson.escuela.backend.modelo.Aval;
import mx.itson.escuela.backend.modelo.Hijo;
import mx.itson.escuela.backend.moodle.Moodle;

/**
 * Arma el progreso académico de un alumno consultando a Moodle en el momento (no se guarda copia):
 * materias, tareas, entregas y calificaciones. Los avales sí salen de la BD del Backend.
 */
@ApplicationScoped
public class ProgresoServicio {

    /** Los profesores de una materia casi nunca cambian: se recuerdan 5 minutos para no preguntar de más. */
    private static final long VIGENCIA_PROFESORES_MS = 5 * 60 * 1000L;

    private record ProfesoresEnMemoria(List<Moodle.Usuario> profesores, long guardadoEn) {
    }

    private final Map<Long, ProfesoresEnMemoria> profesoresPorCurso = new ConcurrentHashMap<>();

    @Inject
    Moodle moodle;

    public Dto.ProgresoDto progreso(Hijo hijo) {
        long alumnoId = hijo.moodleId;

        List<Moodle.Curso> cursos = moodle.cursosDeUsuario(alumnoId);
        List<Long> cursoIds = cursos.stream().map(Moodle.Curso::id).toList();

        List<Moodle.Tarea> tareas = moodle.tareasDeCursos(cursoIds);
        List<Long> tareaIds = tareas.stream().map(Moodle.Tarea::id).toList();

        // Moodle regresa las entregas de todo el grupo: nos quedamos solo con las del alumno.
        Map<Long, Moodle.Entrega> entregaPorTarea = new HashMap<>();
        for (Moodle.Entrega entrega : moodle.entregas(tareaIds)) {
            if (entrega.alumnoId() == alumnoId && entrega.entregada()) {
                entregaPorTarea.put(entrega.tareaId(), entrega);
            }
        }

        Map<Long, Aval> avalPorTarea = new HashMap<>();
        for (Aval aval : Aval.deAlumno(alumnoId)) {
            avalPorTarea.put(aval.tareaId, aval);
        }

        List<Dto.MateriaDto> materias = new ArrayList<>();
        for (Moodle.Curso curso : cursos) {
            Moodle.Boleta boleta = moodle.boleta(curso.id(), alumnoId);

            List<Dto.TareaDto> tareasDeMateria = new ArrayList<>();
            for (Moodle.Tarea tarea : tareas) {
                if (tarea.cursoId() != curso.id()) {
                    continue;
                }
                Moodle.Entrega entrega = entregaPorTarea.get(tarea.id());
                Aval aval = avalPorTarea.get(tarea.id());
                Double calificacion = boleta == null ? null : boleta.porTarea().get(tarea.id());
                tareasDeMateria.add(new Dto.TareaDto(
                        tarea.id(),
                        tarea.nombre(),
                        instante(tarea.fechaLimite()),
                        entrega != null,
                        entrega == null ? null : instante(entrega.fecha()),
                        calificacion,
                        tarea.puntosMaximos(),
                        tarea.requiereAval(),
                        aval == null ? null : new Dto.AvalDto(aval.fecha, aval.tutorNombre)));
            }
            tareasDeMateria.sort(Comparator.comparing(Dto.TareaDto::fechaLimite,
                    Comparator.nullsLast(Comparator.naturalOrder())));

            List<Dto.ProfesorDto> profesores = profesoresDe(curso.id()).stream()
                    .map(p -> new Dto.ProfesorDto(p.id(), p.nombre()))
                    .toList();

            materias.add(new Dto.MateriaDto(curso.id(), curso.clave(), curso.nombre(),
                    boleta == null ? null : boleta.promedio(), profesores, tareasDeMateria));
        }
        materias.sort(Comparator.comparing(Dto.MateriaDto::nombre));

        return new Dto.ProgresoDto(new Dto.HijoDto(alumnoId, hijo.nombre, hijo.matricula), materias, Instant.now());
    }

    /** Profesores de una materia (con memoria temporal). */
    public List<Moodle.Usuario> profesoresDe(long cursoId) {
        ProfesoresEnMemoria guardados = profesoresPorCurso.get(cursoId);
        long ahora = System.currentTimeMillis();
        if (guardados != null && ahora - guardados.guardadoEn() < VIGENCIA_PROFESORES_MS) {
            return guardados.profesores();
        }
        List<Moodle.Usuario> profesores = moodle.profesoresDeCurso(cursoId);
        profesoresPorCurso.put(cursoId, new ProfesoresEnMemoria(profesores, ahora));
        return profesores;
    }

    private static Instant instante(long segundos) {
        return segundos > 0 ? Instant.ofEpochSecond(segundos) : null;
    }
}
