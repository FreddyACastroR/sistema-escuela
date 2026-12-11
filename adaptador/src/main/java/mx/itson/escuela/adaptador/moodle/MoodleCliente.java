package mx.itson.escuela.adaptador.moodle;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;
import java.util.StringJoiner;
import javax.net.ssl.SSLContext;

/**
 * Cliente de bajo nivel de los Web Services de Moodle (protocolo REST sobre HTTPS).
 *
 * COMUNICACIÓN SÍNCRONA (petición/respuesta): quien llama se queda esperando la respuesta de Moodle.
 *
 * CANAL CIFRADO: la conexión es TLS y solo se establece si Moodle presenta un certificado firmado
 * por la CA interna y emitido para el nombre al que se llama. El token viaja en el cuerpo del POST
 * (nunca en la URL), es decir, dentro del canal cifrado.
 *
 * Moodle expone un solo punto de entrada, /webservice/rest/server.php, y recibe por POST:
 *   wstoken            -> token del usuario de servicio (identifica y autoriza a quien llama)
 *   wsfunction         -> nombre de la función (por ejemplo mod_assign_get_assignments)
 *   moodlewsrestformat -> json
 *   ...                -> parámetros de la función; las listas van como nombre[0], nombre[1], ...
 *
 * Los errores de Moodle llegan con HTTP 200 y un JSON {"exception":..., "errorcode":..., "message":...},
 * por eso aquí se revisa el cuerpo y se convierten en {@link MoodleException}.
 */
public class MoodleCliente {

    private static final String RUTA = "/webservice/rest/server.php";

    private final String urlBase;
    private final String token;
    private final Duration tiempoEspera;
    private final HttpClient http;
    private final ObjectMapper json = new ObjectMapper();

    public MoodleCliente(String urlBase, String token, Duration tiempoEspera, SSLContext tls) {
        this.urlBase = urlBase.endsWith("/") ? urlBase.substring(0, urlBase.length() - 1) : urlBase;
        this.token = token;
        this.tiempoEspera = tiempoEspera;
        this.http = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(Duration.ofSeconds(5))
                .followRedirects(HttpClient.Redirect.NEVER)
                .sslContext(tls)
                .build();
    }

    /**
     * Llama una función de Moodle y regresa el JSON de la respuesta.
     *
     * @param funcion    nombre de la función de Web Services
     * @param parametros parámetros ya "aplanados" (ver {@link Parametros})
     */
    public JsonNode llamar(String funcion, Map<String, String> parametros) {
        StringJoiner cuerpo = new StringJoiner("&");
        cuerpo.add(par("wstoken", token));
        cuerpo.add(par("wsfunction", funcion));
        cuerpo.add(par("moodlewsrestformat", "json"));
        parametros.forEach((nombre, valor) -> cuerpo.add(par(nombre, valor)));

        HttpRequest peticion = HttpRequest.newBuilder(URI.create(urlBase + RUTA))
                .timeout(tiempoEspera)
                .header("Content-Type", "application/x-www-form-urlencoded")
                .header("Accept", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(cuerpo.toString(), StandardCharsets.UTF_8))
                .build();

        HttpResponse<String> respuesta;
        try {
            respuesta = http.send(peticion, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        } catch (IOException e) {
            String detalle = e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
            throw new MoodleException("sinrespuesta", "Moodle no responde en " + urlBase + " (" + detalle + ")", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new MoodleException("sinrespuesta", "Se interrumpió la llamada a Moodle", e);
        }

        if (respuesta.statusCode() != 200) {
            // Un 303 aquí casi siempre significa que Moodle no reconoce el nombre con el que se le llamó
            // (ver moodle/config/50-escuela.php).
            throw new MoodleException("http", "Moodle respondió HTTP " + respuesta.statusCode() + " a " + funcion);
        }

        JsonNode nodo;
        try {
            nodo = json.readTree(respuesta.body());
        } catch (IOException e) {
            throw new MoodleException("formato", "Moodle regresó una respuesta que no es JSON en " + funcion, e);
        }
        if (nodo != null && nodo.isObject() && nodo.has("exception")) {
            throw new MoodleException(nodo.path("errorcode").asText("error"),
                    "Moodle rechazó " + funcion + ": " + nodo.path("message").asText());
        }
        return nodo;
    }

    private static String par(String nombre, String valor) {
        return URLEncoder.encode(nombre, StandardCharsets.UTF_8) + "=" + URLEncoder.encode(valor, StandardCharsets.UTF_8);
    }
}
