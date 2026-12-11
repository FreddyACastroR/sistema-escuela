package mx.itson.escuela.adaptador.moodle;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;

/** Arma los parámetros de una función de Moodle con el formato que espera su protocolo REST. */
public final class Parametros {

    private final Map<String, String> valores = new LinkedHashMap<>();

    private Parametros() {
    }

    public static Parametros nuevos() {
        return new Parametros();
    }

    /** Parámetro simple: nombre=valor. */
    public Parametros con(String nombre, Object valor) {
        valores.put(nombre, String.valueOf(valor));
        return this;
    }

    /** Lista: nombre[0]=a, nombre[1]=b, ... */
    public Parametros lista(String nombre, Collection<?> elementos) {
        int i = 0;
        for (Object elemento : elementos) {
            valores.put(nombre + "[" + i + "]", String.valueOf(elemento));
            i++;
        }
        return this;
    }

    public Map<String, String> mapa() {
        return valores;
    }
}
