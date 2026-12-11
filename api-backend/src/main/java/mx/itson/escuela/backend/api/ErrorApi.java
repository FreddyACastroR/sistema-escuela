package mx.itson.escuela.backend.api;

/** Error de negocio que el API regresa al cliente como JSON {"error": "..."} con el código HTTP indicado. */
public class ErrorApi extends RuntimeException {

    private final int estado;

    public ErrorApi(int estado, String mensaje) {
        super(mensaje);
        this.estado = estado;
    }

    public int getEstado() {
        return estado;
    }
}
