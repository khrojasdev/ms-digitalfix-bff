package cl.duoc.digitalfix.bff.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Panel en vivo: el latido de las conexiones SSE (CanalEnVivo.latido) corre
 * con el planificador de Spring. El cliente Kafka esta en application.yml.
 */
@Configuration
@EnableScheduling
public class StreamingConfig {
}
