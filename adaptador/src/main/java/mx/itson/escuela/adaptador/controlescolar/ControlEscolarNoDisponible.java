package mx.itson.escuela.adaptador.controlescolar;

/** Control Escolar no respondió o respondió con un error temporal: el envío debe reintentarse después. */
public class ControlEscolarNoDisponible extends RuntimeException {

    public ControlEscolarNoDisponible(String mensaje) {
        super(mensaje);
    }

    public ControlEscolarNoDisponible(String mensaje, Throwable causa) {
        super(mensaje, causa);
    }
}
