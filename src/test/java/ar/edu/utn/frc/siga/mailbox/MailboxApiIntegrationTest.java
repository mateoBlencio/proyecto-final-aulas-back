package ar.edu.utn.frc.siga.mailbox;

import ar.edu.utn.frc.siga.AbstractIntegrationTest;
import ar.edu.utn.frc.siga.auth.model.SystemRole;
import ar.edu.utn.frc.siga.notification.api.NotificationChannel;
import ar.edu.utn.frc.siga.notification.api.NotificationRecipient;
import ar.edu.utn.frc.siga.notification.internal.channel.ChannelSender;
import ar.edu.utn.frc.siga.notification.internal.render.RenderedNotification;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@Import(MailboxApiIntegrationTest.SilentChannelConfig.class)
@DisplayName("SOL-RN-13: casilla de correo API (sin recepción configurada en el perfil integration)")
class MailboxApiIntegrationTest extends AbstractIntegrationTest {

    private static final String THREADS = "/v1/mailbox/threads";
    private static final String MESSAGES = "/v1/mailbox/messages";

    @Test
    @DisplayName("la casilla es solo del Administrador")
    void onlyAdministrators() throws Exception {
        mockMvcAs("mailbox-consulta@frc.utn.edu.ar", SystemRole.CONSULTA).perform(get(THREADS))
                .andExpect(status().isForbidden());
        mockMvcAsAuxiliar("mailbox-auxiliar@frc.utn.edu.ar").perform(post(MESSAGES)
                        .contentType(MediaType.APPLICATION_JSON).content(mail("docente@frc.utn.edu.ar", "Aviso", "Hola")))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("sin servidor de recepción lo informa en vez de fallar")
    void reportsMissingReception() throws Exception {
        mockMvc.perform(get(THREADS)).andExpect(status().isOk())
                .andExpect(jsonPath("$.reception").value("NOT_CONFIGURED"));
    }

    @Test
    @DisplayName("un correo nuevo queda guardado y se lee en Enviados con su texto y su autor")
    void sendsAndReadsBack() throws Exception {
        String subject = "Aviso " + System.nanoTime();
        String created = mockMvc.perform(post(MESSAGES).contentType(MediaType.APPLICATION_JSON)
                        .content(mail("docente@frc.utn.edu.ar", subject, "Hola <b>Ana</b>")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.messages[0].body").value("Hola <b>Ana</b>"))
                .andExpect(jsonPath("$.messages[0].authorEmail").value("integration-test@frc.utn.edu.ar"))
                .andReturn().getResponse().getContentAsString();
        String id = JsonPath.read(created, "$.id");

        mockMvc.perform(get(THREADS).param("folder", "SENT").param("q", subject)).andExpect(status().isOk())
                .andExpect(jsonPath("$.threads[0].id").value(id));
        mockMvc.perform(post(THREADS + "/" + id + "/replies").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"body\":\"Segundo\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.messages.length()").value(2));
    }

    @Test
    @DisplayName("valida destinatario, asunto y texto; una conversación inexistente responde 404")
    void validates() throws Exception {
        mockMvc.perform(post(MESSAGES).contentType(MediaType.APPLICATION_JSON).content(mail("no-es-correo", "", "")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.to").exists())
                .andExpect(jsonPath("$.errors.subject").exists())
                .andExpect(jsonPath("$.errors.body").exists());
        mockMvc.perform(get(THREADS + "/nada")).andExpect(status().isNotFound());
        mockMvc.perform(post(THREADS + "/actions").contentType(MediaType.APPLICATION_JSON)
                .content("{\"ids\":[\"nada\"],\"action\":\"READ\"}")).andExpect(status().isNotFound());
        mockMvc.perform(post(THREADS + "/actions").contentType(MediaType.APPLICATION_JSON)
                .content("{\"ids\":[],\"action\":\"READ\"}")).andExpect(status().isBadRequest());
        mockMvc.perform(get(THREADS).param("from", "2026-09-10").param("to", "2026-09-01"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get(THREADS).param("size", "500")).andExpect(status().isBadRequest());
    }

    @TestConfiguration
    static class SilentChannelConfig {

        @Bean
        ChannelSender silentChannelSender() {
            return new ChannelSender() {
                @Override
                public NotificationChannel channel() {
                    return NotificationChannel.EMAIL;
                }

                @Override
                public void send(RenderedNotification message, NotificationRecipient recipient) {
                }
            };
        }
    }

    private static String mail(String to, String subject, String body) {
        return "{\"to\":\"%s\",\"subject\":\"%s\",\"body\":\"%s\"}".formatted(to, subject, body);
    }
}
