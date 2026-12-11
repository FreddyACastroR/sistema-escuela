package mx.itson.escuela.adaptador.mensajeria;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.rabbitmq.client.AMQP;
import com.rabbitmq.client.Channel;
import com.rabbitmq.client.Connection;
import com.rabbitmq.client.ConnectionFactory;
import io.quarkus.runtime.ShutdownEvent;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import jakarta.inject.Inject;
import mx.itson.escuela.adaptador.seguridad.CanalSeguro;
import java.util.Date;
import java.util.UUID;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.jboss.logging.Logger;

/**
 * PRODUCTOR de RabbitMQ: publica los eventos del Adaptador en el exchange direct "escuela.direct".
 *
 * Garantías:
 *  - mensajes PERSISTENTES (deliveryMode = 2) en colas durables: sobreviven a un reinicio de RabbitMQ;
 *  - "publisher confirms": al final de cada corrida se espera a que RabbitMQ confirme que recibió todo.
 *    Si no confirma, la corrida se marca como fallida y se repite en el siguiente periodo.
 */
@ApplicationScoped
public class PublicadorEventos {

    private static final Logger LOG = Logger.getLogger(PublicadorEventos.class);

    @ConfigProperty(name = "rabbitmq.host", defaultValue = "localhost")
    String host;

    @ConfigProperty(name = "rabbitmq.port", defaultValue = "5671")
    int port;

    @ConfigProperty(name = "rabbitmq.username", defaultValue = "guest")
    String username;

    @ConfigProperty(name = "rabbitmq.password", defaultValue = "guest")
    String password;

    @Inject
    ObjectMapper json;

    @Inject
    CanalSeguro canalSeguro;

    private Connection conexion;
    private Channel canal;

    /**
     * Publica un evento como JSON.
     *
     * @param routingKey "calificaciones" o "capturas" (ver {@link Topologia})
     */
    public synchronized void publicar(String routingKey, Object evento) throws Exception {
        try {
            conectar();
            AMQP.BasicProperties propiedades = new AMQP.BasicProperties.Builder()
                    .contentType("application/json")
                    .contentEncoding("UTF-8")
                    .deliveryMode(2) // 2 = persistente
                    .messageId(UUID.randomUUID().toString())
                    .timestamp(new Date())
                    .build();
            // basicPublish(exchange, ROUTING KEY, propiedades, cuerpo)
            canal.basicPublish(Topologia.EXCHANGE, routingKey, propiedades, json.writeValueAsBytes(evento));
        } catch (Exception e) {
            cerrar(); // la próxima publicación abrirá una conexión nueva
            throw e;
        }
    }

    /** Espera (máximo 10 s) a que RabbitMQ confirme todos los mensajes publicados desde la última confirmación. */
    public synchronized void esperarConfirmacion() throws Exception {
        if (canal == null) {
            return;
        }
        try {
            canal.waitForConfirmsOrDie(10_000);
        } catch (Exception e) {
            cerrar();
            throw e;
        }
    }

    private void conectar() throws Exception {
        if (canal != null && canal.isOpen()) {
            return;
        }
        cerrar();
        ConnectionFactory fabrica = new ConnectionFactory();
        fabrica.setHost(host);
        fabrica.setPort(port);
        fabrica.setUsername(username);
        fabrica.setPassword(password);
        fabrica.setConnectionTimeout(5000);
        // AMQPS: el canal con RabbitMQ va cifrado con TLS y el cliente verifica que el certificado del
        // broker esté firmado por la CA interna y corresponda al nombre al que se conecta.
        fabrica.useSslProtocol(canalSeguro.contexto());
        fabrica.enableHostnameVerification();
        // La reconexión la hacemos nosotros en la siguiente publicación.
        fabrica.setAutomaticRecoveryEnabled(false);

        conexion = fabrica.newConnection("adaptador-publicador");
        canal = conexion.createChannel();
        Topologia.declarar(canal);
        canal.confirmSelect();
        LOG.infof("Publicador conectado a RabbitMQ por AMQPS (TLS) en %s:%d (exchange '%s', tipo direct)", host, port, Topologia.EXCHANGE);
    }

    private void cerrar() {
        try {
            if (conexion != null && conexion.isOpen()) {
                conexion.close();
            }
        } catch (Exception ignorada) {
            // nada que hacer
        }
        conexion = null;
        canal = null;
    }

    void alDetener(@Observes ShutdownEvent ev) {
        synchronized (this) {
            cerrar();
        }
    }
}
