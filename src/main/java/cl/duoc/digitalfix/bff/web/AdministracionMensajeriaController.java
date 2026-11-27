package cl.duoc.digitalfix.bff.web;

import cl.duoc.digitalfix.bff.cliente.ClienteAdministracionMensajeria;
import cl.duoc.digitalfix.bff.cliente.ClienteAdministracionMensajeria.Sistema;
import cl.duoc.digitalfix.bff.contexto.SaneadorDeParametros;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.RestController;

/**
 * Pantalla de administracion de la mensajeria (solo ADMIN):
 *
 * - /api/admin/rabbitmq/**  ->  ms-digitalfix-rabbitadmin (queues, exchanges, bindings)
 * - /api/admin/kafka/**     ->  ms-digitalfix-kafkaadmin (topics, consumer-groups, cluster)
 *
 * Se quita el prefijo y el resto de la ruta se reenvia tal cual, con los
 * parametros saneados y el contexto del usuario en cabeceras.
 */
@RestController
@RequestMapping("/api/admin")
public class AdministracionMensajeriaController {

    private static final String RABBITMQ = "/api/admin/rabbitmq";
    private static final String KAFKA = "/api/admin/kafka";

    private final ClienteAdministracionMensajeria cliente;

    public AdministracionMensajeriaController(ClienteAdministracionMensajeria cliente) {
        this.cliente = cliente;
    }

    @RequestMapping(value = {"/rabbitmq/**", "/kafka/**"},
            method = {RequestMethod.GET, RequestMethod.POST, RequestMethod.PUT, RequestMethod.PATCH, RequestMethod.DELETE})
    public ResponseEntity<String> proxy(HttpServletRequest peticion, @RequestBody(required = false) String cuerpo) {
        String uri = peticion.getRequestURI();
        Sistema sistema = uri.startsWith(KAFKA) ? Sistema.KAFKA : Sistema.RABBITMQ;
        String ruta = uri.substring((sistema == Sistema.KAFKA ? KAFKA : RABBITMQ).length());
        if (ruta.isEmpty()) {
            ruta = "/";
        }

        ResponseEntity<String> respuesta = cliente.llamar(sistema, HttpMethod.valueOf(peticion.getMethod()), ruta,
                SaneadorDeParametros.sanear(peticion.getParameterMap()), cuerpo);

        HttpHeaders cabeceras = new HttpHeaders();
        MediaType tipo = respuesta.getHeaders().getContentType();
        if (tipo != null) {
            cabeceras.setContentType(tipo);
        }
        return new ResponseEntity<>(respuesta.getBody(), cabeceras, respuesta.getStatusCode());
    }
}
