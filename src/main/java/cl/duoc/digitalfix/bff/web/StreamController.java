package cl.duoc.digitalfix.bff.web;

import cl.duoc.digitalfix.bff.contexto.ContextoUsuario;
import cl.duoc.digitalfix.bff.contexto.ContextoUsuarioHolder;
import cl.duoc.digitalfix.bff.error.SolicitudInvalida;
import cl.duoc.digitalfix.bff.streaming.CanalEnVivo;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/**
 * GET /api/stream/panel: canal Server-Sent Events con la actividad de las
 * ordenes y las alertas de SLA de la empresa, a medida que llegan por Kafka.
 *
 * El frontend lo abre con fetch (no EventSource) para mandar el token en la
 * cabecera Authorization, como en cualquier otra llamada; asi el token nunca
 * viaja en la URL.
 */
@RestController
@RequestMapping("/api/stream")
public class StreamController {

    private final CanalEnVivo canal;

    public StreamController(CanalEnVivo canal) {
        this.canal = canal;
    }

    @GetMapping(value = "/panel", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter panel() {
        ContextoUsuario usuario = ContextoUsuarioHolder.actual();
        if (usuario == null) {
            throw new SolicitudInvalida("No hay contexto de usuario para esta peticion.");
        }
        if (!CanalEnVivo.puedeSuscribirse(usuario)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Tu rol no tiene panel en vivo.");
        }
        try {
            return canal.suscribir(usuario);
        } catch (CanalEnVivo.LimiteDeConexiones e) {
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, e.getMessage());
        }
    }
}
