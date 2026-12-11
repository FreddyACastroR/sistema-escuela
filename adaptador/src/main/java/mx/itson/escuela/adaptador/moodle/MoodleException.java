package mx.itson.escuela.adaptador.moodle;

/**
 * Error al comunicarse con Moodle: no respondió, respondió con un código HTTP inesperado
 * o regresó un error de sus Web Services (token inválido, falta de permisos, etc.).
 */
public class MoodleException extends RuntimeException {

    private final String codigo;

    public MoodleException(String codigo, String mensaje) {
        super(mensaje);
        this.codigo = codigo;
    }

    public MoodleException(String codigo, String mensaje, Throwable causa) {
        super(mensaje, causa);
        this.codigo = codigo;
    }

    /** Código de error de Moodle (por ejemplo "invalidtoken") o uno propio ("sinrespuesta", "http"). */
    public String getCodigo() {
        return codigo;
    }
}
