package mx.itson.escuela.backend.seguridad;

import jakarta.enterprise.context.ApplicationScoped;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.ConcurrentHashMap;
import org.eclipse.microprofile.config.inject.ConfigProperty;

/**
 * Límite de intentos de inicio de sesión (defensa contra adivinar contraseñas por fuerza bruta).
 *
 * Se cuentan los intentos FALLIDOS por cuenta y dirección de origen. Al llegar al máximo dentro de
 * la ventana, esa combinación queda bloqueada un tiempo: durante el bloqueo ni siquiera se compara
 * la contraseña, así que seguir probando no sirve de nada. Un inicio de sesión correcto borra la cuenta.
 *
 * El contador vive en memoria: basta para un solo servidor. Con varias réplicas del Backend iría
 * en un almacén compartido (por ejemplo Redis).
 */
@ApplicationScoped
public class LimiteIntentos {

    private static final int LIMPIAR_A_PARTIR_DE = 5_000;

    @ConfigProperty(name = "escuela.login.max-intentos", defaultValue = "5")
    int maxIntentos;

    @ConfigProperty(name = "escuela.login.bloqueo-minutos", defaultValue = "15")
    int bloqueoMinutos;

    private record Estado(int fallos, Instant primerFallo, Instant bloqueadoHasta) {
    }

    private final ConcurrentHashMap<String, Estado> estados = new ConcurrentHashMap<>();

    /** @return segundos que faltan para poder volver a intentar; 0 si no está bloqueado */
    public long segundosBloqueado(String correo, String origen) {
        Estado estado = estados.get(clave(correo, origen));
        if (estado == null || estado.bloqueadoHasta() == null) {
            return 0;
        }
        long faltan = Duration.between(Instant.now(), estado.bloqueadoHasta()).toSeconds();
        return Math.max(faltan, 0);
    }

    /**
     * Anota un intento fallido.
     *
     * @return segundos de bloqueo si con este fallo se alcanzó el máximo; 0 si todavía quedan intentos
     */
    public long registrarFallo(String correo, String origen) {
        Instant ahora = Instant.now();
        Duration ventana = Duration.ofMinutes(bloqueoMinutos);
        if (estados.size() > LIMPIAR_A_PARTIR_DE) {
            limpiar(ahora, ventana);
        }
        Estado nuevo = estados.compute(clave(correo, origen), (k, anterior) -> {
            boolean vencido = anterior == null
                    || (anterior.bloqueadoHasta() != null && !ahora.isBefore(anterior.bloqueadoHasta()))
                    || Duration.between(anterior.primerFallo(), ahora).compareTo(ventana) > 0;
            int fallos = vencido ? 1 : anterior.fallos() + 1;
            Instant primero = vencido ? ahora : anterior.primerFallo();
            Instant hasta = fallos >= maxIntentos ? ahora.plus(ventana) : null;
            return new Estado(fallos, primero, hasta);
        });
        return nuevo.bloqueadoHasta() == null ? 0 : ventana.toSeconds();
    }

    public void registrarExito(String correo, String origen) {
        estados.remove(clave(correo, origen));
    }

    public int maxIntentos() {
        return maxIntentos;
    }

    private void limpiar(Instant ahora, Duration ventana) {
        estados.values().removeIf(e -> e.bloqueadoHasta() != null
                ? !ahora.isBefore(e.bloqueadoHasta())
                : Duration.between(e.primerFallo(), ahora).compareTo(ventana) > 0);
    }

    private static String clave(String correo, String origen) {
        return correo + "|" + origen;
    }
}
