package cl.duoc.digitalfix.bff.streaming;

import cl.duoc.digitalfix.bff.contexto.ContextoUsuario;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.time.Duration;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Conexiones abiertas del panel en vivo (Server-Sent Events) y a quien se le
 * envia cada evento de Kafka.
 *
 * - Cada empresa ve solo lo suyo (empresaId del evento = empresa del token).
 * - ADMIN y SUPERVISOR: toda la actividad y las alertas de SLA.
 * - AUDITOR: la actividad, sin alertas.
 * - CLIENTE: solo sus ordenes, con lo minimo (estado, tecnico y hora); el
 *   motivo de una liberacion es interno y no se le envia.
 * - TECNICO: solo un aviso de que cambio una orden de su empresa (numero y
 *   hora, sin datos de la orden). Con eso su pantalla "Mis ordenes" se
 *   recarga al instante y workorders decide que le muestra: si se la
 *   asignaron, reasignaron o cancelaron, lo ve sin apretar Actualizar.
 *
 * Un latido cada 25 s mantiene viva la conexion a traves de proxies y
 * detecta las que se cortaron. Cada usuario puede tener hasta
 * {@value #MAX_POR_USUARIO} pestanas conectadas.
 */
@Service
public class CanalEnVivo {

    private static final Logger log = LoggerFactory.getLogger(CanalEnVivo.class);

    static final int MAX_POR_USUARIO = 5;
    static final Duration DURACION = Duration.ofMinutes(30);
    public static final String ACTIVIDAD = "actividad";
    public static final String ALERTA = "alerta";

    private final ObjectMapper json;
    private final Map<Long, Set<Suscripcion>> porEmpresa = new ConcurrentHashMap<>();

    public CanalEnVivo(ObjectMapper json) {
        this.json = json;
    }

    record Suscripcion(SseEmitter emisor, ContextoUsuario usuario) {
        boolean tiene(String rol) {
            return usuario.roles().stream().anyMatch(r -> r.equalsIgnoreCase(rol));
        }

        boolean gestiona() {
            return tiene("ADMIN") || tiene("SUPERVISOR");
        }
    }

    public static boolean puedeSuscribirse(ContextoUsuario usuario) {
        Suscripcion s = new Suscripcion(null, usuario);
        return s.gestiona() || s.tiene("AUDITOR") || s.tiene("CLIENTE") || s.tiene("TECNICO");
    }

    /** @throws LimiteDeConexiones si el usuario ya tiene demasiadas pestanas abiertas */
    public SseEmitter suscribir(ContextoUsuario usuario) {
        Set<Suscripcion> deLaEmpresa = porEmpresa.computeIfAbsent(usuario.empresaId(), id -> ConcurrentHashMap.newKeySet());
        long abiertas = deLaEmpresa.stream().filter(s -> s.usuario().oid().equals(usuario.oid())).count();
        if (abiertas >= MAX_POR_USUARIO) {
            throw new LimiteDeConexiones(MAX_POR_USUARIO);
        }

        SseEmitter emisor = new SseEmitter(DURACION.toMillis());
        Suscripcion suscripcion = new Suscripcion(emisor, usuario);
        deLaEmpresa.add(suscripcion);
        emisor.onCompletion(() -> quitar(suscripcion));
        emisor.onTimeout(() -> {
            quitar(suscripcion);
            emisor.complete();
        });
        emisor.onError(error -> quitar(suscripcion));

        // Primer mensaje: el navegador sabe que quedo conectado y cada cuanto
        // reintentar si se corta.
        enviar(suscripcion, SseEmitter.event().name("conectado").reconnectTime(5000)
                .data(Map.of("empresaId", usuario.empresaId()), MediaType.APPLICATION_JSON));
        log.info("Panel en vivo: {} conectado (empresa {}, {} conexiones)", usuario.oid(), usuario.empresaId(),
                deLaEmpresa.size());
        return emisor;
    }

    /** Reparte un evento de Kafka a las conexiones de su empresa que pueden verlo. */
    public int difundir(String tipo, String valor) {
        JsonNode evento;
        try {
            evento = json.readTree(valor);
        } catch (IOException | RuntimeException e) {
            log.warn("Evento de {} ilegible, no se reenvia: {}", tipo, e.getMessage());
            return 0;
        }
        if (evento == null || !evento.hasNonNull("empresaId")) {
            log.warn("Evento de {} sin empresaId, no se reenvia.", tipo);
            return 0;
        }
        Set<Suscripcion> deLaEmpresa = porEmpresa.get(evento.get("empresaId").asLong());
        if (deLaEmpresa == null || deLaEmpresa.isEmpty()) {
            return 0;
        }

        int enviados = 0;
        for (Suscripcion s : deLaEmpresa) {
            JsonNode paraEl = recortar(s, tipo, evento);
            if (paraEl != null && enviar(s, SseEmitter.event().name(tipo).data(paraEl, MediaType.APPLICATION_JSON))) {
                enviados++;
            }
        }
        return enviados;
    }

    /** Lo que cada rol ve del evento; null si no le corresponde. */
    JsonNode recortar(Suscripcion s, String tipo, JsonNode evento) {
        if (s.gestiona()) {
            return evento;
        }
        if (!ACTIVIDAD.equals(tipo)) {
            return null;
        }
        if (s.tiene("AUDITOR")) {
            return evento;
        }
        if (s.tiene("CLIENTE") && s.usuario().oid().equals(evento.path("creadorId").asText(null))) {
            ObjectNode minimo = json.createObjectNode();
            for (String campo : new String[] {"ordenId", "estadoAnterior", "estadoNuevo", "ocurridoEn"}) {
                minimo.set(campo, evento.get(campo));
            }
            if (!"POR_REASIGNAR".equals(evento.path("estadoNuevo").asText())) {
                minimo.set("tecnicoNombre", evento.get("tecnicoNombre"));
            }
            return minimo;
        }
        if (s.tiene("TECNICO")) {
            ObjectNode aviso = json.createObjectNode();
            aviso.set("ordenId", evento.get("ordenId"));
            aviso.set("ocurridoEn", evento.get("ocurridoEn"));
            return aviso;
        }
        return null;
    }

    @Scheduled(fixedRate = 25_000)
    public void latido() {
        porEmpresa.values().forEach(conexiones -> conexiones.forEach(s -> enviar(s, SseEmitter.event().comment("latido"))));
    }

    public int conexiones() {
        return porEmpresa.values().stream().mapToInt(Set::size).sum();
    }

    private boolean enviar(Suscripcion s, SseEmitter.SseEventBuilder evento) {
        try {
            s.emisor().send(evento);
            return true;
        } catch (IOException | IllegalStateException e) {
            // El navegador se fue (pestana cerrada, red cortada).
            quitar(s);
            return false;
        }
    }

    private void quitar(Suscripcion s) {
        Set<Suscripcion> deLaEmpresa = porEmpresa.get(s.usuario().empresaId());
        if (deLaEmpresa != null && deLaEmpresa.remove(s)) {
            log.debug("Panel en vivo: {} desconectado", s.usuario().oid());
        }
    }

    /** Demasiadas conexiones abiertas del mismo usuario. */
    public static class LimiteDeConexiones extends RuntimeException {
        public LimiteDeConexiones(int maximo) {
            super("Ya tienes " + maximo + " pestanas con el panel en vivo abierto. Cierra alguna e intenta de nuevo.");
        }
    }
}
