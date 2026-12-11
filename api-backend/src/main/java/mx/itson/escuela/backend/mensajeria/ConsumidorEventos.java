package mx.itson.escuela.backend.mensajeria;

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
import java.util.function.Consumer;
import mx.itson.escuela.backend.api.AlertasResource;
import mx.itson.escuela.backend.modelo.Alerta;
import mx.itson.escuela.backend.seguridad.CanalSeguro;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.jboss.logging.Logger;

/**
 * CONSUMIDOR de RabbitMQ dentro del API Backend (comunicación ASÍNCRONA).
 *
 * Escucha dos colas:
 *   backend.calificaciones -> detecta bajas de rendimiento y genera alertas para los tutores
 *   backend.capturas       -> guarda qué profesores no capturaron calificaciones a tiempo
 *
 * El Backend no sabe cuándo corre el Adaptador ni necesita que esté encendido: solo procesa lo que
 * haya en sus colas. Si el Backend está apagado, los mensajes lo esperan en RabbitMQ.
 */
@ApplicationScoped
public class ConsumidorEventos {

    private static final Logger LOG = Logger.getLogger(ConsumidorEventos.class);

    @ConfigProperty(name = "rabbitmq.host", defaultValue = "localhost")
    String host;

    @ConfigProperty(name = "rabbitmq.port", defaultValue = "5671")
    int port;

    @ConfigProperty(name = "rabbitmq.username", defaultValue = "guest")
    String username;

    @ConfigProperty(name = "rabbitmq.password", defaultValue = "guest")
    String password;

    @Inject
    ProcesadorEventos procesador;

    @Inject
    DifusorAlertas difusor;

    @Inject
    ObjectMapper json;

    @Inject
    CanalSeguro canalSeguro;

    private volatile Connection conexion;
    private volatile boolean detenido;

    void alIniciar(@Observes StartupEvent ev) {
        // La conexión se intenta en un hilo aparte para no detener el arranque si RabbitMQ aún no está listo.
        Thread hilo = new Thread(this::conectarConReintentos, "rabbitmq-conexion");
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
                try {
                    Thread.sleep(3000);
                } catch (InterruptedException interrumpido) {
                    Thread.currentThread().interrupt();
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
        // Si RabbitMQ se reinicia, el cliente se reconecta solo y vuelve a suscribir los consumidores.
        fabrica.setAutomaticRecoveryEnabled(true);
        fabrica.setNetworkRecoveryInterval(5000);

        conexion = fabrica.newConnection("api-backend");
        Channel canal = conexion.createChannel();
        Topologia.declarar(canal);

        // Como mucho 10 mensajes sin confirmar a la vez.
        canal.basicQos(10);

        // autoAck = false: cada mensaje se confirma (ack) hasta que terminó de procesarse.
        canal.basicConsume(Topologia.COLA_BACKEND_CALIFICACIONES, false,
                (etiqueta, entrega) -> atender(canal, entrega, this::alLlegarCalificacion),
                etiqueta -> { });
        canal.basicConsume(Topologia.COLA_BACKEND_CAPTURAS, false,
                (etiqueta, entrega) -> atender(canal, entrega, this::alLlegarReporteDeCapturas),
                etiqueta -> { });

        LOG.infof("Conectado a RabbitMQ por AMQPS (TLS) en %s:%d. Escuchando '%s' y '%s'.", host, port,
                Topologia.COLA_BACKEND_CALIFICACIONES, Topologia.COLA_BACKEND_CAPTURAS);
    }

    /** Procesa un mensaje y lo confirma. Si falla, se reintenta una vez; si vuelve a fallar se descarta. */
    private void atender(Channel canal, Delivery entrega, Consumer<JsonNode> accion) throws IOException {
        long etiqueta = entrega.getEnvelope().getDeliveryTag();
        try {
            JsonNode mensaje = json.readTree(entrega.getBody());
            accion.accept(mensaje);
            canal.basicAck(etiqueta, false);
        } catch (Exception e) {
            boolean reintentar = !entrega.getEnvelope().isRedeliver();
            LOG.errorf(e, "No se pudo procesar un mensaje de '%s' (%s)", entrega.getEnvelope().getRoutingKey(),
                    reintentar ? "se reintentará una vez" : "se descarta");
            // basicNack(etiqueta, multiple, requeue)
            canal.basicNack(etiqueta, false, reintentar);
        }
    }

    private void alLlegarCalificacion(JsonNode mensaje) {
        Alerta alerta = procesador.calificacion(mensaje);
        if (alerta != null) {
            LOG.infof("ALERTA [%s] %s", alerta.tipo, alerta.mensaje);
            // La alerta ya está guardada; ahora se empuja a las apps conectadas (notificación en tiempo real).
            difusor.difundir(AlertasResource.dto(alerta));
        }
    }

    private void alLlegarReporteDeCapturas(JsonNode mensaje) {
        int pendientes = procesador.capturas(mensaje);
        LOG.infof("Reporte de capturas recibido: %d tarea(s) con calificaciones pendientes fuera de plazo.", pendientes);
    }
}
