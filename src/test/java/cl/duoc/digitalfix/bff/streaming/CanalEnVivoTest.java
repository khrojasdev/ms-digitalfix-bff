package cl.duoc.digitalfix.bff.streaming;

import cl.duoc.digitalfix.bff.contexto.ContextoUsuario;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Quien recibe que por el panel en vivo. */
class CanalEnVivoTest {

    private final ObjectMapper json = new ObjectMapper();
    private final CanalEnVivo canal = new CanalEnVivo(json);

    private static ContextoUsuario usuario(String oid, long empresa, String rol) {
        return new ContextoUsuario(oid, empresa, List.of(rol));
    }

    private static String actividad(long empresa, String creador, String estado) {
        return "{\"ordenId\":5,\"empresaId\":" + empresa + ",\"creadorId\":\"" + creador + "\",\"estadoAnterior\":"
                + "\"EN_DESPLAZAMIENTO\",\"estadoNuevo\":\"" + estado + "\",\"tecnicoNombre\":\"Ana\","
                + "\"nota\":\"Problema de salud\",\"autorId\":\"oid-ana\",\"ocurridoEn\":\"2026-11-27T13:00:00Z\"}";
    }

    private static final String ALERTA = "{\"tipo\":\"SIN_TECNICO\",\"ordenId\":5,\"empresaId\":7,\"activa\":true}";

    @Test
    void elSupervisorVeTodoLoDeSuEmpresaYNadaDeOtra() {
        canal.suscribir(usuario("oid-sup", 7, "SUPERVISOR"));
        canal.suscribir(usuario("oid-otra", 8, "ADMIN"));

        assertThat(canal.difundir(CanalEnVivo.ACTIVIDAD, actividad(7, "oid-cli", "POR_REASIGNAR"))).isEqualTo(1);
        assertThat(canal.difundir(CanalEnVivo.ALERTA, ALERTA)).isEqualTo(1);
        assertThat(canal.difundir(CanalEnVivo.ACTIVIDAD, actividad(9, "oid-cli", "CREADA"))).isZero();
    }

    @Test
    void elClienteSoloVeSusOrdenesConLoMinimoYSinAlertas() throws Exception {
        CanalEnVivo.Suscripcion cliente = new CanalEnVivo.Suscripcion(null, usuario("oid-cli", 7, "CLIENTE"));

        JsonNode suya = canal.recortar(cliente, CanalEnVivo.ACTIVIDAD, json.readTree(actividad(7, "oid-cli", "EN_EJECUCION")));
        assertThat(suya.get("estadoNuevo").asText()).isEqualTo("EN_EJECUCION");
        assertThat(suya.get("tecnicoNombre").asText()).isEqualTo("Ana");
        assertThat(suya.has("nota")).isFalse();
        assertThat(suya.has("autorId")).isFalse();

        JsonNode liberada = canal.recortar(cliente, CanalEnVivo.ACTIVIDAD, json.readTree(actividad(7, "oid-cli", "POR_REASIGNAR")));
        assertThat(liberada.has("tecnicoNombre")).isFalse();
        assertThat(liberada.has("nota")).isFalse();

        assertThat(canal.recortar(cliente, CanalEnVivo.ACTIVIDAD, json.readTree(actividad(7, "oid-otro", "CREADA")))).isNull();
        assertThat(canal.recortar(cliente, CanalEnVivo.ALERTA, json.readTree(ALERTA))).isNull();
    }

    @Test
    void elAuditorVeLaActividadPeroNoLasAlertas() throws Exception {
        CanalEnVivo.Suscripcion auditor = new CanalEnVivo.Suscripcion(null, usuario("oid-aud", 7, "AUDITOR"));
        assertThat(canal.recortar(auditor, CanalEnVivo.ACTIVIDAD, json.readTree(actividad(7, "x", "CREADA")))).isNotNull();
        assertThat(canal.recortar(auditor, CanalEnVivo.ALERTA, json.readTree(ALERTA))).isNull();
    }

    @Test
    void elTecnicoSoloRecibeElAvisoDeQueUnaOrdenCambio() throws Exception {
        assertThat(CanalEnVivo.puedeSuscribirse(usuario("oid-tec", 7, "TECNICO"))).isTrue();
        CanalEnVivo.Suscripcion tecnico = new CanalEnVivo.Suscripcion(null, usuario("oid-tec", 7, "TECNICO"));

        JsonNode aviso = canal.recortar(tecnico, CanalEnVivo.ACTIVIDAD, json.readTree(actividad(7, "oid-cli", "POR_REASIGNAR")));
        assertThat(aviso.get("ordenId").asLong()).isEqualTo(5);
        assertThat(aviso.has("ocurridoEn")).isTrue();
        assertThat(aviso.has("nota")).isFalse();
        assertThat(aviso.has("tecnicoNombre")).isFalse();
        assertThat(aviso.has("creadorId")).isFalse();
        assertThat(canal.recortar(tecnico, CanalEnVivo.ALERTA, json.readTree(ALERTA))).isNull();
    }

    @Test
    void hayUnLimiteDePestanasPorUsuario() {
        assertThat(CanalEnVivo.puedeSuscribirse(usuario("oid-cli", 7, "CLIENTE"))).isTrue();
        assertThat(CanalEnVivo.puedeSuscribirse(new ContextoUsuario("oid-x", 7L, List.of()))).isFalse();

        for (int i = 0; i < CanalEnVivo.MAX_POR_USUARIO; i++) {
            canal.suscribir(usuario("oid-sup", 7, "SUPERVISOR"));
        }
        assertThatThrownBy(() -> canal.suscribir(usuario("oid-sup", 7, "SUPERVISOR")))
                .isInstanceOf(CanalEnVivo.LimiteDeConexiones.class);
        assertThat(canal.conexiones()).isEqualTo(CanalEnVivo.MAX_POR_USUARIO);
    }

    @Test
    void unMensajeIlegibleOSinEmpresaNoSeReenvia() {
        canal.suscribir(usuario("oid-sup", 7, "SUPERVISOR"));
        assertThat(canal.difundir(CanalEnVivo.ACTIVIDAD, "{roto")).isZero();
        assertThat(canal.difundir(CanalEnVivo.ACTIVIDAD, "{\"ordenId\":1}")).isZero();
    }
}
