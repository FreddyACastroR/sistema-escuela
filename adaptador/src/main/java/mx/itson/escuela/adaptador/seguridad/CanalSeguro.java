package mx.itson.escuela.adaptador.seguridad;

import jakarta.enterprise.context.ApplicationScoped;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.security.cert.Certificate;
import java.security.cert.CertificateFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManagerFactory;
import org.eclipse.microprofile.config.inject.ConfigProperty;

/**
 * Cifrado de los canales que este servicio ABRE hacia otros (Moodle, RabbitMQ y Control Escolar).
 *
 * Construye un contexto TLS que confía ÚNICAMENTE en la autoridad certificadora (CA) interna del
 * sistema, no en las CA públicas del sistema operativo. Con él, cada conexión saliente:
 *   - va cifrada (TLS 1.3, o 1.2 si el otro extremo no ofrece 1.3);
 *   - solo se establece si el servidor presenta un certificado firmado por nuestra CA y emitido
 *     para el nombre al que nos conectamos. Si alguien suplanta al servidor, la conexión falla.
 *
 * Este archivo es IGUAL en el API Backend y en el Adaptador.
 */
@ApplicationScoped
public class CanalSeguro {

    @ConfigProperty(name = "escuela.tls.ca", defaultValue = "/tls/ca.crt")
    String rutaCa;

    private SSLContext contexto;

    /** Contexto TLS con la CA interna como única raíz de confianza. Se carga una sola vez. */
    public synchronized SSLContext contexto() {
        if (contexto == null) {
            contexto = cargar(rutaCa);
        }
        return contexto;
    }

    /** Rechaza cualquier URL que no sea https://: este servicio no habla con nadie en claro. */
    public static String exigirHttps(String nombre, String url) {
        String esquema = URI.create(url).getScheme();
        if (!"https".equalsIgnoreCase(esquema)) {
            throw new IllegalStateException(nombre + " debe ser una dirección https:// (se recibió '" + url
                    + "'). Los canales sin cifrar no están permitidos.");
        }
        return url;
    }

    private static SSLContext cargar(String rutaCa) {
        try (InputStream entrada = Files.newInputStream(Path.of(rutaCa))) {
            KeyStore confianza = KeyStore.getInstance(KeyStore.getDefaultType());
            confianza.load(null, null);
            int n = 0;
            for (Certificate certificado : CertificateFactory.getInstance("X.509").generateCertificates(entrada)) {
                confianza.setCertificateEntry("ca-escuela-" + n++, certificado);
            }
            if (n == 0) {
                throw new IllegalStateException("El archivo " + rutaCa + " no contiene ningún certificado.");
            }
            TrustManagerFactory fabrica = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
            fabrica.init(confianza);

            SSLContext tls = SSLContext.getInstance("TLSv1.3");
            tls.init(null, fabrica.getTrustManagers(), null);
            return tls;
        } catch (IOException | GeneralSecurityException e) {
            throw new IllegalStateException("No se pudo cargar la CA de confianza desde " + rutaCa
                    + ". ¿Terminó bien el contenedor 'pki'?", e);
        }
    }
}
