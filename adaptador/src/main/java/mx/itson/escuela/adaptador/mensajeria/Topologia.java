package mx.itson.escuela.adaptador.mensajeria;

import com.rabbitmq.client.BuiltinExchangeType;
import com.rabbitmq.client.Channel;
import java.io.IOException;

/**
 * Exchange, colas y bindings de RabbitMQ que usa el sistema (paradigma ROUTING, exchange DIRECT).
 *
 *                                   routing key "calificaciones"
 *   Adaptador --> [escuela.direct] ------------------------------> control-escolar.calificaciones --> Adaptador --> Control Escolar
 *                        |          ------------------------------> backend.calificaciones ---------> API Backend (alertas)
 *                        |          routing key "capturas"
 *                        +----------------------------------------> backend.capturas ---------------> API Backend (control de capturas)
 *
 * Las declaraciones son idempotentes: si ya existen con las mismas propiedades no pasa nada, así que
 * no importa qué servicio arranque primero. Este archivo es IGUAL en el API Backend y en el Adaptador.
 */
public final class Topologia {

    /** Exchange de tipo DIRECT: entrega el mensaje a las colas cuyo binding es igual a la routing key. */
    public static final String EXCHANGE = "escuela.direct";

    public static final String RK_CALIFICACIONES = "calificaciones";
    public static final String RK_CAPTURAS = "capturas";

    /** Calificaciones pendientes de entregar al sistema de Control Escolar. */
    public static final String COLA_CONTROL_ESCOLAR = "control-escolar.calificaciones";
    /** Copia de las calificaciones para que el API Backend detecte bajas de rendimiento. */
    public static final String COLA_BACKEND_CALIFICACIONES = "backend.calificaciones";
    /** Reportes de tareas que los profesores no calificaron a tiempo. */
    public static final String COLA_BACKEND_CAPTURAS = "backend.capturas";

    private Topologia() {
    }

    public static void declarar(Channel canal) throws IOException {
        // durable = true: el exchange y las colas sobreviven a un reinicio de RabbitMQ.
        canal.exchangeDeclare(EXCHANGE, BuiltinExchangeType.DIRECT, true);

        // queueDeclare(nombre, durable, exclusive, autoDelete, argumentos)
        canal.queueDeclare(COLA_CONTROL_ESCOLAR, true, false, false, null);
        canal.queueDeclare(COLA_BACKEND_CALIFICACIONES, true, false, false, null);
        canal.queueDeclare(COLA_BACKEND_CAPTURAS, true, false, false, null);

        // queueBind(cola, exchange, BINDING KEY)
        canal.queueBind(COLA_CONTROL_ESCOLAR, EXCHANGE, RK_CALIFICACIONES);
        canal.queueBind(COLA_BACKEND_CALIFICACIONES, EXCHANGE, RK_CALIFICACIONES);
        canal.queueBind(COLA_BACKEND_CAPTURAS, EXCHANGE, RK_CAPTURAS);
    }
}
