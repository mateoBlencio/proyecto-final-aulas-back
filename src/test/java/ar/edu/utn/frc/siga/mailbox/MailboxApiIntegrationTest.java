package ar.edu.utn.frc.siga.mailbox;

import java.nio.charset.StandardCharsets;
import org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.mock.web.MockMultipartFile;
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

import static org.hamcrest.Matchers.startsWith;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@Import(MailboxApiIntegrationTest.SilentChannelConfig.class)
@DisplayName("SOL-RN-13: casilla de correo API (sin recepción configurada en el perfil integration)")
class MailboxApiIntegrationTest extends AbstractIntegrationTest {

    private static final String THREADS = "/v1/mailbox/threads";
    private static final String DRAFTS = "/v1/mailbox/drafts";
    private static final String CANNED = "/v1/mailbox/canned-replies";
    private static final String MESSAGES = "/v1/mailbox/messages";

    @Test
    @DisplayName("la casilla es solo del Administrador")
    void onlyAdministrators() throws Exception {
        mockMvcAs("mailbox-consulta@frc.utn.edu.ar", SystemRole.CONSULTA).perform(get(THREADS))
                .andExpect(status().isForbidden());
        mockMvcAsAuxiliar("mailbox-auxiliar@frc.utn.edu.ar").perform(sending(mail("docente@frc.utn.edu.ar", "Aviso", "Hola")))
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
        String created = mockMvc.perform(sending(mail("docente@frc.utn.edu.ar", subject, "<p>Hola <b>Ana</b></p>")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.messages[0].body").value("Hola Ana"))
                .andExpect(jsonPath("$.messages[0].authorEmail").value("integration-test@frc.utn.edu.ar"))
                .andReturn().getResponse().getContentAsString();
        String id = JsonPath.read(created, "$.id");

        mockMvc.perform(get(THREADS).param("folder", "SENT").param("q", subject)).andExpect(status().isOk())
                .andExpect(jsonPath("$.threads[0].id").value(id));
        mockMvc.perform(sending("{\"threadId\":\"%s\",\"to\":\"docente@frc.utn.edu.ar\",\"subject\":\"Re: %s\",\"body\":\"Segundo\"}"
                        .formatted(id, subject)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.messages.length()").value(2));
    }

    @Test
    @DisplayName("valida destinatario, asunto y texto; una conversación inexistente responde 404")
    void validates() throws Exception {
        mockMvc.perform(sending(mail("no-es-correo", "", "")))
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

    @Test
    @DisplayName("los archivos enviados se guardan, salen con el correo y se bajan como descarga")
    void sendsAndDownloadsFiles() throws Exception {
        String subject = "Archivos " + System.nanoTime();
        String created = mockMvc.perform(sending(mail("docente@frc.utn.edu.ar", subject, "Va la lista"))
                        .file(new MockMultipartFile("files", "a/ula\u00f1.html", "text/html", "<script>1</script>".getBytes())))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.messages[0].attachments[0].name").value("a_ula\u00f1.html"))
                .andExpect(jsonPath("$.messages[0].attachments[0].size").value(18))
                .andReturn().getResponse().getContentAsString();

        mockMvc.perform(get(THREADS + "/" + JsonPath.read(created, "$.id") + "/attachments")
                        .param("messageId", JsonPath.<String>read(created, "$.messages[0].id")).param("index", "0"))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.APPLICATION_OCTET_STREAM))
                .andExpect(header().string("Content-Disposition", startsWith("attachment;")))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(content().bytes("<script>1</script>".getBytes()));
        mockMvc.perform(get(THREADS).param("folder", "SENT").param("q", subject).param("withAttachments", "true"))
                .andExpect(jsonPath("$.totalThreads").value(1));
    }

    @Test
    @DisplayName("cada persona ve y cambia solo sus borradores; enviar descarta el usado")
    void keepsPrivateDrafts() throws Exception {
        MockMvc other = mockMvcAs("mailbox-otra@frc.utn.edu.ar", SystemRole.ADMINISTRADOR);
        String body = "{\"to\":\"docente@\",\"cc\":[\"a@frc.utn.edu.ar\"],\"subject\":\"Idea\",\"body\":\"<p>Hola<script>1</script></p>\"}";
        String saved = mockMvc.perform(post(DRAFTS).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.body").value("<p>Hola</p>"))
                .andExpect(jsonPath("$.cc[0]").value("a@frc.utn.edu.ar")).andReturn().getResponse().getContentAsString();
        int id = JsonPath.read(saved, "$.id");

        other.perform(get(DRAFTS)).andExpect(jsonPath("$.length()").value(0));
        other.perform(put(DRAFTS + "/" + id).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isNotFound());
        other.perform(delete(DRAFTS + "/" + id)).andExpect(status().isNoContent());
        mockMvc.perform(get(DRAFTS)).andExpect(jsonPath("$[0].id").value(id));

        mockMvc.perform(sending("{\"draftId\":%d,\"to\":\"docente@frc.utn.edu.ar\",\"subject\":\"Idea\",\"body\":\"Hola\"}"
                .formatted(id))).andExpect(status().isCreated());
        mockMvc.perform(get(DRAFTS)).andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    @DisplayName("las respuestas predefinidas son compartidas y no repiten nombre")
    void sharesCannedReplies() throws Exception {
        MockMvc other = mockMvcAs("mailbox-otra@frc.utn.edu.ar", SystemRole.ADMINISTRADOR);
        String name = "Acuse " + System.nanoTime();
        String reply = "{\"name\":\"%s\",\"body\":\"<p>Recibido</p>\"}";
        String saved = mockMvc.perform(post(CANNED).contentType(MediaType.APPLICATION_JSON).content(reply.formatted(name)))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        int id = JsonPath.read(saved, "$.id");

        other.perform(post(CANNED).contentType(MediaType.APPLICATION_JSON).content(reply.formatted(name.toUpperCase())))
                .andExpect(status().isConflict());
        other.perform(put(CANNED + "/" + id).contentType(MediaType.APPLICATION_JSON).content(reply.formatted(name + " 2")))
                .andExpect(status().isOk());
        mockMvc.perform(get(CANNED)).andExpect(jsonPath("$[?(@.id == %d)].name".formatted(id)).value(name + " 2"));
        other.perform(delete(CANNED + "/" + id)).andExpect(status().isNoContent());
        mockMvcAs("mailbox-consulta@frc.utn.edu.ar", SystemRole.CONSULTA).perform(get(CANNED))
                .andExpect(status().isForbidden());
    }

    private static MockMultipartHttpServletRequestBuilder sending(String mail) {
        return multipart(MESSAGES).file(new MockMultipartFile("mail", "", MediaType.APPLICATION_JSON_VALUE,
                mail.getBytes(StandardCharsets.UTF_8)));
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
