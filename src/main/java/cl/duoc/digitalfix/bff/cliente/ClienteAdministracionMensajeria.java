package cl.duoc.digitalfix.bff.cliente;

import cl.duoc.digitalfix.bff.contexto.CabecerasDeContexto;
import cl.duoc.digitalfix.bff.contexto.ContextoUsuario;
import cl.duoc.digitalfix.bff.contexto.ContextoUsuarioHolder;
import cl.duoc.digitalfix.bff.error.ServicioNoDisponible;
import cl.duoc.digitalfix.bff.error.SolicitudInvalida;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;
import org.springframework.util.MultiValueMap;
import org.springframework.util.StringUtils;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;

import java.time.Duration;
import java.util.Map;

/**
 * Cliente hacia los administradores de mensajeria: ms-digitalfix-rabbitadmin
 * (colas, exchanges, bindings y DLQ) y ms-digitalfix-kafkaadmin (topicos,
 * configuraciones y consumer groups). Ninguno de los dos se expone fuera de la
 * red interna; el unico camino desde el navegador es el BFF, con rol ADMIN.
 */
@Component
public class ClienteAdministracionMensajeria {

    private static final Logger log = LoggerFactory.getLogger(ClienteAdministracionMensajeria.class);

    public enum Sistema { RABBITMQ, KAFKA }

    private final Map<Sistema, RestClient> clientes;
    private final Map<Sistema, Cortacircuitos> cortacircuitos = Map.of(
            Sistema.RABBITMQ, new Cortacircuitos(3, Duration.ofSeconds(15)),
            Sistema.KAFKA, new Cortacircuitos(3, Duration.ofSeconds(15)));

    public ClienteAdministracionMensajeria(@Qualifier("restClientRabbitadmin") RestClient rabbitadmin,
                                           @Qualifier("restClientKafkaadmin") RestClient kafkaadmin) {
        this.clientes = Map.of(Sistema.RABBITMQ, rabbitadmin, Sistema.KAFKA, kafkaadmin);
    }

    public ResponseEntity<String> llamar(Sistema sistema, HttpMethod metodo, String ruta,
                                         MultiValueMap<String, String> parametros, String cuerpo) {
        ContextoUsuario contexto = ContextoUsuarioHolder.actual();
        if (contexto == null) {
            throw new SolicitudInvalida("No hay contexto de usuario para esta peticion.");
        }
        String nombre = sistema == Sistema.RABBITMQ ? "rabbitadmin" : "kafkaadmin";
        String aviso = "El administrador de " + (sistema == Sistema.RABBITMQ ? "RabbitMQ" : "Kafka")
                + " no esta disponible en este momento. Intenta de nuevo en unos segundos.";
        Cortacircuitos circuito = cortacircuitos.get(sistema);
        if (circuito.estaAbierto()) {
            throw new ServicioNoDisponible(nombre, aviso, null);
        }

        // Cambiar la topologia queda en el log con quien lo hizo.
        if (metodo != HttpMethod.GET) {
            log.info("{} <- {} {} por {} (empresa {})", nombre, metodo, ruta, contexto.oid(), contexto.empresaId());
        }
        try {
            ResponseEntity<String> respuesta = Reintentos.conUnReintento(
                    metodo, () -> ejecutar(clientes.get(sistema), metodo, ruta, parametros, cuerpo, contexto));
            circuito.registrarExito();
            return respuesta;
        } catch (ResourceAccessException e) {
            circuito.registrarFallo();
            log.warn("{} no respondio a {} {}: {}", nombre, metodo, ruta, e.getMessage());
            throw new ServicioNoDisponible(nombre, aviso, e);
        }
    }

    private ResponseEntity<String> ejecutar(RestClient cliente, HttpMethod metodo, String ruta,
                                            MultiValueMap<String, String> parametros, String cuerpo,
                                            ContextoUsuario contexto) {
        RestClient.RequestBodySpec peticion = cliente.method(metodo)
                .uri(constructor -> constructor.path(ruta).queryParams(parametros).build())
                .headers(cabeceras -> ponerContexto(cabeceras, contexto));
        if (StringUtils.hasText(cuerpo)) {
            peticion = peticion.contentType(MediaType.APPLICATION_JSON).body(cuerpo);
        }
        return peticion.retrieve()
                .onStatus(HttpStatusCode::isError, (solicitud, respuesta) -> { })
                .toEntity(String.class);
    }

    private static void ponerContexto(HttpHeaders cabeceras, ContextoUsuario contexto) {
        cabeceras.set(CabecerasDeContexto.OID, contexto.oid());
        cabeceras.set(CabecerasDeContexto.EMPRESA, String.valueOf(contexto.empresaId()));
        cabeceras.set(CabecerasDeContexto.ROLES, contexto.rolesComoTexto());
    }
}
