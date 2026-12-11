package mx.itson.escuela.backend.mensajeria;

import io.smallrye.mutiny.Multi;
import io.smallrye.mutiny.operators.multi.processors.BroadcastProcessor;
import jakarta.enterprise.context.ApplicationScoped;
import mx.itson.escuela.backend.api.Dto;

/**
 * Reparte cada alerta nueva a todas las apps conectadas en ese momento al canal en tiempo real
 * (GET /api/alertas/stream). Si no hay nadie conectado no pasa nada: la alerta ya quedó guardada
 * en la base de datos y la app la verá al abrirse.
 */
@ApplicationScoped
public class DifusorAlertas {

    private final BroadcastProcessor<Dto.AlertaDto> canal = BroadcastProcessor.create();

    public void difundir(Dto.AlertaDto alerta) {
        canal.onNext(alerta);
    }

    public Multi<Dto.AlertaDto> flujo() {
        return canal;
    }
}
