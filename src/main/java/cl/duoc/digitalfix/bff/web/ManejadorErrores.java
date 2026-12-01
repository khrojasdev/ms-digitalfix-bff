package cl.duoc.digitalfix.bff.web;

import cl.duoc.digitalfix.bff.error.ErrorDeMicroservicio;
import cl.duoc.digitalfix.bff.error.ServicioNoDisponible;
import cl.duoc.digitalfix.bff.error.SolicitudInvalida;
import cl.duoc.digitalfix.bff.web.dto.RespuestaError;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.resource.NoResourceFoundException;

/**
 * Traduce cualquier excepcion a un cuerpo de error uniforme.
 *
 * Regla que no se negocia: al cliente nunca le llega un stacktrace ni el
 * nombre de una clase interna. Lo que se registra en el log es otra cosa:
 * ahi si va el detalle, porque el log no lo ve el atacante.
 */
@RestControllerAdvice
public class ManejadorErrores {

    private static final Logger log = LoggerFactory.getLogger(ManejadorErrores.class);

    /** El microservicio contesto con un error suyo: se devuelve tal cual. */
    @ExceptionHandler(ErrorDeMicroservicio.class)
    public ResponseEntity<String> deMicroservicio(ErrorDeMicroservicio e) {
        return ResponseEntity.status(e.getCodigo())
                .contentType(MediaType.APPLICATION_JSON)
                .body(e.getCuerpo());
    }

    @ExceptionHandler(ServicioNoDisponible.class)
    public ResponseEntity<RespuestaError> noDisponible(ServicioNoDisponible e,
                                                       HttpServletRequest peticion) {
        log.warn("microservicio {} no disponible: {}", e.getServicio(), e.getMessage());
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .body(RespuestaError.de("servicio_no_disponible", e.getMessage(),
                                        peticion.getRequestURI()));
    }

    @ExceptionHandler(SolicitudInvalida.class)
    public ResponseEntity<RespuestaError> invalida(SolicitudInvalida e,
                                                   HttpServletRequest peticion) {
        return ResponseEntity.badRequest()
                .body(RespuestaError.de("solicitud_invalida", e.getMessage(),
                                        peticion.getRequestURI()));
    }

    /**
     * Ninguna ruta del BFF atiende esa direccion. Antes caia en el manejador
     * generico y respondia 500 "error inesperado", lo que escondia el motivo
     * real (por ejemplo, una imagen del BFF desplegada sin el controlador de
     * ordenes). Ahora responde 404 y el log dice que ruta falto.
     */
    @ExceptionHandler(NoResourceFoundException.class)
    public ResponseEntity<RespuestaError> rutaInexistente(NoResourceFoundException e,
                                                          HttpServletRequest peticion) {
        log.warn("ninguna ruta del BFF atiende {} {}", peticion.getMethod(), peticion.getRequestURI());
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
                .body(RespuestaError.de("ruta_no_encontrada",
                                        "La ruta solicitada no existe en el BFF.",
                                        peticion.getRequestURI()));
    }

    /**
     * Rechazos explicitos de un controlador del BFF (por ejemplo, el panel en
     * vivo sin rol o con demasiadas pestanas). El tipo de contenido va fijo
     * porque la peticion puede haber pedido text/event-stream.
     */
    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<RespuestaError> rechazada(ResponseStatusException e, HttpServletRequest peticion) {
        return ResponseEntity.status(e.getStatusCode())
                .contentType(MediaType.APPLICATION_JSON)
                .body(RespuestaError.de("solicitud_rechazada", e.getReason(), peticion.getRequestURI()));
    }

    /**
     * El cliente corto la conexion mientras se le escribia (cerro la pestana,
     * se fue de la pagina o un intermediario cerro una conexion larga, como
     * hace el API Gateway con el canal en vivo a los 29 s). No es un fallo del
     * servidor: no hay a quien responderle, asi que no se escribe nada y solo
     * queda la traza en debug. Si se dejara al manejador generico, el log se
     * llenaria de stacktraces y ademas intentaria escribir un JSON de error
     * sobre una respuesta text/event-stream, que es lo que provocaba el
     * HttpMessageNotWritableException.
     */
    @ExceptionHandler(IOException.class)
    public void clienteSeFue(IOException e, HttpServletRequest peticion) {
        log.debug("el cliente cerro la conexion en {}: {}", peticion.getRequestURI(), e.getMessage());
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<RespuestaError> inesperado(Exception e, HttpServletRequest peticion) {
        log.error("error inesperado en {}", peticion.getRequestURI(), e);
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(RespuestaError.de("error_interno",
                                        "Ocurrio un error inesperado.",
                                        peticion.getRequestURI()));
    }
}
