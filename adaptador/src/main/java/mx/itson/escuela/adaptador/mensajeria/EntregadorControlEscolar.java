package mx.itson.escuela.adaptador.mensajeria;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.rabbitmq.client.Channel;
import com.rabbitmq.client.Connection;
import com.rabbitmq.client.ConnectionFactory;
import com.rabbitmq.client.Delivery;
import io.quarkus.runtime.ShutdownEvent;
import io.quarkus.runtime.StartupEvent;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import jakarta.inject.Inject;
import java.io.IOException;
import java.util.concurrent.atomic.AtomicLong;
import mx.itson.escuela.adaptador.controlescolar.ControlEscolarCliente;
import mx.itson.escuela.adaptador.controlescolar.ControlEscolarNoDisponible;
import mx.itson.escuela.adaptador.controlescolar.RegistroControlEscolar;
import mx.itson.escuela.adaptador.controlescolar.Traductor;
import mx.itson.escuela.adaptador.seguridad.CanalSeguro;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.jboss.logging.Logger;

/**
 * CONSUMIDOR de la cola "control-escolar.calificaciones": toma cada calificación, la traduce al
 * formato de Control Escolar y se la entrega por HTTP.
 *
 * Aquí se ve por qué el envío es ASÍNCRONO:
 *   - Si Control Escolar está APAGADO o lento, el mensaje NO se confirma: regresa a la cola (nack con
 *     requeue) y se vuelve a intentar unos segundos después. Mientras tanto las calificaciones nuevas
 *     se van acumulando en la cola, sin perderse y sin detener a Moodle ni al resto del sistema.
 *   - Cuando Control Escolar vuelve, la cola se vacía sola, en orden.
 *   - Solo se confirma (ack) un mensaje cuando Control Escolar respondió que lo registró.
 *     Entrega "al menos una vez": si un mensaje se repite, Control Escolar lo detecta y no lo duplica.
 */
@ApplicationScoped
public class EntregadorControlEscolar {

    private static final Logger LOG = Logger.getLogger(EntregadorControlEscolar.class);

    @ConfigProperty(name = "rabbitmq.host", defaultValue = "localhost")
    String host;

    @ConfigProperty(name = "rabbitmq.port", defaultValue = "5671")
    int port;

    @ConfigProperty(name = "rabbitmq.username", defaultValue = "guest")
    String username;

    @ConfigProperty(name = "rabbitmq.password", defaultValue = "guest")
    String password;

    /** Segundos de espera antes de regresar a la cola un mensaje que no se pudo entregar. */
    @ConfigProperty(name = "adaptador.reintento-segundos", defaultValue = "5")
    int reintentoSegundos;

    @Inject
    ControlEscolarCliente controlEscolar;

    @Inject
    ObjectMapper json;

    @Inject
    CanalSeguro canalSeguro;

    private final AtomicLong entregadas = new AtomicLong();
    private final AtomicLong reintentos = new AtomicLong();
    private final AtomicLong rechazadas = new AtomicLong();

    private volatile Connection conexion;
    private volatile boolean detenido;

    void alIniciar(@Observes StartupEvent ev) {
        Thread hilo = new Thread(this::conectarConReintentos, "rabbitmq-entregador");
        hilo.setDaemon(true);
        hilo.start();
    }

    void alDetener(@Observes ShutdownEvent ev) {
        detenido = true;
        try {
            if (conexion != null && conexion.isOpen()) {
                conexion.close();
            }
        } catch (Exception ignorada) {
            // nada que hacer al apagar
        }
    }

    private void conectarConReintentos() {
        while (!detenido) {
            try {
                conectar();
                return;
            } catch (Exception e) {
                LOG.warnf("RabbitMQ no disponible en %s:%d (%s). Reintento en 3 s.", host, port, e.getMessage());
                if (!dormir(3)) {
                    return;
                }
            }
        }
    }

    private void conectar() throws Exception {
        ConnectionFactory fabrica = new ConnectionFactory();
        fabrica.setHost(host);
        fabrica.setPort(port);
        fabrica.setUsername(username);
        fabrica.setPassword(password);
        fabrica.setConnectionTimeout(5000);
        // AMQPS: canal cifrado con TLS y certificado del broker verificado contra la CA interna.
        fabrica.useSslProtocol(canalSeguro.contexto());
        fabrica.enableHostnameVerification();
        // Si RabbitMQ se reinicia, el cliente se reconecta solo y vuelve a suscribir el consumidor.
        fabrica.setAutomaticRecoveryEnabled(true);
        fabrica.setNetworkRecoveryInterval(5000);

        conexion = fabrica.newConnection("adaptador-entregador");
        Channel canal = conexion.createChannel();
        Topologia.declarar(canal);

        // Un mensaje a la vez: hasta que se confirma uno, RabbitMQ no entrega el siguiente.
        // Así, si Control Escolar está caído, los demás mensajes esperan en la cola (estado "Ready").
        canal.basicQos(1);

        // autoAck = false: la confirmación es manual, después de que Control Escolar respondió.
        canal.basicConsume(Topologia.COLA_CONTROL_ESCOLAR, false,
                (etiqueta, entrega) -> entregar(canal, entrega),
                etiqueta -> { });

        LOG.infof("Entregador conectado a RabbitMQ por AMQPS (TLS) en %s:%d. Escuchando '%s'.", host, port, Topologia.COLA_CONTROL_ESCOLAR);
    }

    private void entregar(Channel canal, Delivery entrega) throws IOException {
        long etiqueta = entrega.getEnvelope().getDeliveryTag();
        try {
            JsonNode mensaje = json.readTree(entrega.getBody());
            RegistroControlEscolar registro = Traductor.traducir(mensaje);

            String estado = controlEscolar.registrar(registro);

            canal.basicAck(etiqueta, false);
            entregadas.incrementAndGet();
            LOG.infof("Entregada a Control Escolar: %s %s = %s (%s)", registro.matricula(), registro.claveMateria(),
                    registro.calificacion(), estado);
        } catch (ControlEscolarNoDisponible e) {
            reintentos.incrementAndGet();
            LOG.warnf("%s. El mensaje regresa a la cola; reintento en %d s.", e.getMessage(), reintentoSegundos);
            dormir(reintentoSegundos);
            // basicNack(etiqueta, multiple, requeue = true): el mensaje vuelve a la cola.
            canal.basicNack(etiqueta, false, true);
        } catch (IOException | RuntimeException e) {
            // Mensaje ilegible, incompleto o que Control Escolar rechaza: reintentar no lo arreglaría. Se descarta.
            rechazadas.incrementAndGet();
            LOG.errorf("Mensaje descartado: %s", e.getMessage());
            canal.basicNack(etiqueta, false, false);
        }
    }

    /** @return false si el hilo fue interrumpido */
    private static boolean dormir(int segundos) {
        try {
            Thread.sleep(segundos * 1000L);
            return true;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    public boolean conectado() {
        return conexion != null && conexion.isOpen();
    }

    public long entregadas() {
        return entregadas.get();
    }

    public long reintentos() {
        return reintentos.get();
    }

    public long rechazadas() {
        return rechazadas.get();
    }
}
