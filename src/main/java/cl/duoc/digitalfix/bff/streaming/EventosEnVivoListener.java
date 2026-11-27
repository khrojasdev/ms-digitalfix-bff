package cl.duoc.digitalfix.bff.streaming;

import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/**
 * Lee los dos topicos de streaming y los reenvia al navegador por SSE.
 *
 * Cada instancia del BFF usa su propio consumer group (bff-panel-<host>):
 * todas reciben todos los eventos, porque cada una tiene sus propias
 * conexiones abiertas. Es lo contrario de report y notify, que comparten el
 * grupo para repartirse el trabajo.
 *
 * Empieza por lo mas reciente (auto-offset-reset=latest): el panel muestra
 * lo que pasa desde que se abre; la foto inicial la da GET /api/reports/en-vivo.
 * Reenviar no tiene efectos que reintentar: un mensaje ilegible se registra y
 * se salta (la DLT con el original la mantiene report).
 */
@Component
@ConditionalOnProperty(prefix = "digitalfix.kafka", name = "habilitado", havingValue = "true", matchIfMissing = true)
public class EventosEnVivoListener {

    private static final Logger log = LoggerFactory.getLogger(EventosEnVivoListener.class);

    private final CanalEnVivo canal;

    public EventosEnVivoListener(CanalEnVivo canal) {
        this.canal = canal;
    }

    @KafkaListener(id = "bff-actividad", topics = "${digitalfix.kafka.topicos.actividad}",
            groupId = "${digitalfix.kafka.grupo}")
    public void actividad(ConsumerRecord<String, String> registro) {
        reenviar(CanalEnVivo.ACTIVIDAD, registro);
    }

    @KafkaListener(id = "bff-alertas", topics = "${digitalfix.kafka.topicos.alertas}",
            groupId = "${digitalfix.kafka.grupo}")
    public void alertas(ConsumerRecord<String, String> registro) {
        reenviar(CanalEnVivo.ALERTA, registro);
    }

    private void reenviar(String tipo, ConsumerRecord<String, String> registro) {
        if (registro.value() == null) {
            return;
        }
        int enviados = canal.difundir(tipo, registro.value());
        log.debug("[{}] particion {} offset {} -> {} conexiones", registro.topic(), registro.partition(),
                registro.offset(), enviados);
    }
}
