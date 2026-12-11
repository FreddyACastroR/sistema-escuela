package mx.itson.escuela.adaptador.controlescolar;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PostConstruct;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import mx.itson.escuela.adaptador.seguridad.CanalSeguro;
import org.eclipse.microprofile.config.inject.ConfigProperty;

/**
 * Cliente HTTPS del sistema de Control Escolar. Envía una calificación ya traducida a su formato.
 *
 * Dos medidas en el mismo canal:
 *   - TLS: la conexión va cifrada y solo se establece si Control Escolar presenta un certificado
 *     firmado por la CA interna (el Adaptador sabe que le entrega al Control Escolar verdadero);
 *   - llave de API en el encabezado X-API-Key: Control Escolar sabe que quien registra es el Adaptador.
 *     La llave viaja dentro del canal cifrado.
 */
@ApplicationScoped
public class ControlEscolarCliente {

    @ConfigProperty(name = "control-escolar.url")
    String url;

    @ConfigProperty(name = "control-escolar.api-key")
    String apiKey;

    @Inject
    ObjectMapper json;

    @Inject
    CanalSeguro canalSeguro;

    private HttpClient http;

    @PostConstruct
    void iniciar() {
        CanalSeguro.exigirHttps("control-escolar.url", url);
        http = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(Duration.ofSeconds(3))
                .sslContext(canalSeguro.contexto())
                .build();
    }

    /**
     * @return estado que reporta Control Escolar: REGISTRADA, ACTUALIZADA o SIN_CAMBIOS
     * @throws ControlEscolarNoDisponible si no responde o falla temporalmente (hay que reintentar)
     * @throws IllegalArgumentException   si rechaza el registro (reintentar no serviría)
     */
    public String registrar(RegistroControlEscolar registro) {
        String cuerpo;
        try {
            cuerpo = json.writeValueAsString(registro);
        } catch (IOException e) {
            throw new IllegalArgumentException("No se pudo convertir el registro a JSON", e);
        }

        HttpRequest peticion = HttpRequest.newBuilder(URI.create(url + "/api/calificaciones"))
                .timeout(Duration.ofSeconds(8))
                .header("Content-Type", "application/json")
                .header("X-API-Key", apiKey)
                .POST(HttpRequest.BodyPublishers.ofString(cuerpo, StandardCharsets.UTF_8))
                .build();

        HttpResponse<String> respuesta;
        try {
            respuesta = http.send(peticion, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        } catch (IOException e) {
            String detalle = e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
            throw new ControlEscolarNoDisponible("Control Escolar no responde (" + detalle + ")", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ControlEscolarNoDisponible("Se interrumpió el envío a Control Escolar", e);
        }

        int estado = respuesta.statusCode();
        if (estado >= 200 && estado < 300) {
            try {
                return json.readTree(respuesta.body()).path("estado").asText("REGISTRADA");
            } catch (IOException e) {
                return "REGISTRADA";
            }
        }
        if (estado >= 500 || estado == 408 || estado == 429) {
            throw new ControlEscolarNoDisponible("Control Escolar respondió HTTP " + estado);
        }
        throw new IllegalArgumentException("Control Escolar rechazó el registro (HTTP " + estado + "): " + respuesta.body());
    }
}
