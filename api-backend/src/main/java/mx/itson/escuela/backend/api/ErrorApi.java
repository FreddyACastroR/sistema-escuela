package mx.itson.escuela.backend.api;

/** Error de negocio que el API regresa al cliente como JSON {"error": "..."} con el código HTTP indicado. */
public class ErrorApi extends RuntimeException {

    private final int estado;
    private final long reintentarEnSegundos;

    public ErrorApi(int estado, String mensaje) {
        this(estado, mensaje, 0);
    }

    /** @param reintentarEnSegundos si es mayor que 0 se envía en el encabezado Retry-After */
    public ErrorApi(int estado, String mensaje, long reintentarEnSegundos) {
        super(mensaje);
        this.estado = estado;
        this.reintentarEnSegundos = reintentarEnSegundos;
    }

    public int getEstado() {
        return estado;
    }

    public long getReintentarEnSegundos() {
        return reintentarEnSegundos;
    }
}
