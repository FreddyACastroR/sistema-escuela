package mx.itson.escuela.adaptador.controlescolar;

import com.fasterxml.jackson.databind.JsonNode;
import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * Traduce una calificación extraída de Moodle al formato de Control Escolar.
 * Aquí está la razón de ser del ADAPTADOR: ninguno de los dos sistemas conoce el formato del otro.
 *
 *   Moodle                                   Control Escolar
 *   -------------------------------          ---------------------------
 *   usuario (id interno de Moodle)     ->    matrícula
 *   curso (id interno de Moodle)       ->    clave de la materia
 *   calificación en escala 0 a 100     ->    escala 0 a 10 con un decimal
 */
public final class Traductor {

    private Traductor() {
    }

    public static RegistroControlEscolar traducir(JsonNode calificacionExtraida) {
        String matricula = calificacionExtraida.path("alumno").path("matricula").asText("").trim();
        String claveMateria = calificacionExtraida.path("materia").path("clave").asText("").trim();
        String periodo = calificacionExtraida.path("periodo").asText("").trim();
        JsonNode calificacion = calificacionExtraida.path("calificacion");

        if (matricula.isEmpty()) {
            throw new IllegalArgumentException("El alumno no tiene matrícula en Moodle; Control Escolar no puede identificarlo");
        }
        if (claveMateria.isEmpty() || periodo.isEmpty() || !calificacion.isNumber()) {
            throw new IllegalArgumentException("Calificación incompleta: falta la materia, el periodo o el valor");
        }

        BigDecimal sobreDiez = BigDecimal.valueOf(calificacion.asDouble())
                .divide(BigDecimal.TEN, 1, RoundingMode.HALF_UP);

        return new RegistroControlEscolar(
                matricula,
                calificacionExtraida.path("alumno").path("nombre").asText(""),
                claveMateria,
                calificacionExtraida.path("materia").path("nombre").asText(""),
                periodo,
                sobreDiez);
    }
}
