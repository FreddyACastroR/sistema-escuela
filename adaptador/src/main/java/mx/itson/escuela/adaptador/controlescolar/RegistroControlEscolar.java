package mx.itson.escuela.adaptador.controlescolar;

import java.math.BigDecimal;

/**
 * Calificación en el formato que entiende el sistema de Control Escolar (su propio contrato):
 * identifica al alumno por matrícula y a la materia por clave, y usa escala 0 a 10 con un decimal.
 */
public record RegistroControlEscolar(String matricula, String alumno, String claveMateria, String materia,
        String periodo, BigDecimal calificacion) {
}
