package ar.edu.utn.frc.siga.auth;

import org.springframework.context.annotation.Import;
import ar.edu.utn.frc.siga.auth.model.TourSection;
import ar.edu.utn.frc.siga.testsupport.IntegrationTestData;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.hasItem;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ar.edu.utn.frc.siga.AbstractIntegrationTest;
import ar.edu.utn.frc.siga.auth.repository.UserRepository;
import ar.edu.utn.frc.siga.notification.api.NotificationRequest;
import ar.edu.utn.frc.siga.notification.api.NotificationSender;
import ar.edu.utn.frc.siga.notification.api.NotificationTemplate;
import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.ObjectMapper;

@Import(IntegrationTestData.class)
@DisplayName("Alta de usuario por invitación (integración)")
class UserInvitationApiIntegrationTest extends AbstractIntegrationTest {

    private static final String PASSWORD = "Cuaderno-Violeta-7391";

    @Autowired
    private IntegrationTestData testData;
    @Autowired
    private WebApplicationContext context;
    @Autowired
    private ObjectMapper objectMapper;
    @Autowired
    private UserRepository userRepository;
    @Autowired
    private JdbcTemplate jdbcTemplate;
    @MockitoSpyBean
    private NotificationSender notificationSender;

    private static String uniqueEmail() {
        return "invitado" + System.nanoTime() + "@frc.utn.edu.ar";
    }

    private ResultActions create(String email, String roles) throws Exception {
        return mockMvc.perform(post("/v1/users").contentType(MediaType.APPLICATION_JSON).content("""
                {"email":"%s","firstName":"Ana","lastName":"Nueva","initialRoles":[%s]}
                """.formatted(email, roles)));
    }

    private MockMvc anonymous() {
        return MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    private ResultActions send(String path, String body) throws Exception {
        return anonymous().perform(post(path).contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private ResultActions login(String email, String password) throws Exception {
        return send("/auth/login", "{\"email\":\"%s\",\"password\":\"%s\"}".formatted(email, password));
    }

    private ResultActions setPassword(String token) throws Exception {
        return send("/auth/reset-password", "{\"token\":\"%s\",\"newPassword\":\"%s\"}".formatted(token, PASSWORD));
    }

    private String invitationToken(String email) {
        ArgumentCaptor<NotificationRequest> sent = ArgumentCaptor.forClass(NotificationRequest.class);
        verify(notificationSender, atLeastOnce()).send(sent.capture());
        String link = sent.getAllValues().stream()
                .filter(request -> request.template() == NotificationTemplate.ACCOUNT_INVITATION)
                .filter(request -> request.recipients().getFirst().email().equals(email))
                .map(request -> (String) request.model().get("enlace"))
                .findFirst().orElseThrow();
        assertThat(link).contains("/crear-contrasena#token=");
        return link.substring(link.indexOf("#token=") + 7);
    }

    @Test
    @DisplayName("AUTH-RN-10: el alta manda un enlace de un solo uso de 72 horas y la persona entra con la contraseña que elige")
    void invitedUserChoosesThePassword() throws Exception {
        String email = uniqueEmail();
        create(email, "").andExpect(status().isCreated());

        String token = invitationToken(email);
        Instant expiry = jdbcTemplate.queryForObject("SELECT fecha_expiracion AT TIME ZONE 'UTC' FROM token_recuperacion_clave t "
                + "JOIN usuario u USING (id_usuario) WHERE u.correo = ?", java.sql.Timestamp.class, email).toInstant();
        assertThat(expiry).isBetween(Instant.now().plus(Duration.ofHours(71)), Instant.now().plus(Duration.ofHours(73)));

        setPassword(token).andExpect(status().isNoContent());
        login(email, PASSWORD).andExpect(status().isOk());
        setPassword(token).andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("AUTH-RN-10: una contraseña mandada en el alta se ignora, así quien crea la cuenta no la conoce")
    void aPasswordInTheRequestIsIgnored() throws Exception {
        String email = uniqueEmail();
        mockMvc.perform(post("/v1/users").contentType(MediaType.APPLICATION_JSON).content("""
                {"email":"%s","password":"%s","firstName":"Ana","lastName":"Nueva"}
                """.formatted(email, PASSWORD))).andExpect(status().isCreated());

        login(email, PASSWORD).andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("AUTH-RN-10: si la invitación no se puede encolar, el usuario no queda creado")
    void failedInvitationRollsBack() throws Exception {
        String email = uniqueEmail();
        doThrow(new IllegalStateException("cola caída")).when(notificationSender).send(any());

        create(email, "").andExpect(status().is5xxServerError());

        assertThat(userRepository.existsByEmail(email)).isFalse();
    }

    @Test
    @DisplayName("AUTH-RN-02: el alta da el rol en varios edificios, y si uno falla no crea nada")
    void severalBuildingsInOneRequest() throws Exception {
        String role = "{\"role\":\"ADMINISTRADOR\",\"scopeType\":\"BUILDING\",\"scopeId\":%d}";
        String first = role.formatted(testData.edificio().getId());
        String second = role.formatted(testData.edificio().getId());

        create(uniqueEmail(), first + "," + second).andExpect(status().isCreated());
        assertRejected(first + "," + role.formatted(999999999L));
        assertRejected(first + "," + first);
        assertRejected("{\"role\":\"ADMINISTRADOR\",\"scopeType\":\"GLOBAL\"}," + first);
    }

    private void assertRejected(String roles) throws Exception {
        String email = uniqueEmail();
        create(email, roles).andExpect(status().is4xxClientError());
        assertThat(userRepository.existsByEmail(email)).isFalse();
    }

    @Test
    @DisplayName("AUTH-RN-10: verificar el correo distingue uno libre, uno ajeno a la facultad y uno ya registrado")
    void verifiesTheEmail() throws Exception {
        String taken = uniqueEmail();
        create(taken, "").andExpect(status().isCreated());

        verifyEmail(uniqueEmail()).andExpect(status().isNoContent());
        verifyEmail("ajeno@gmail.com").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.email[0]").value("El correo tiene que ser institucional."));
        verifyEmail(taken.toUpperCase()).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.email[0]").value("Ya hay un usuario con ese correo."));
    }

    private ResultActions verifyEmail(String email) throws Exception {
        return mockMvc.perform(post("/v1/users/email-verification").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"%s\"}".formatted(email)));
    }

    @Test
    @DisplayName("AUTH-RN-11: cada recorrido queda pendiente hasta que el usuario lo ve, y puede volver a empezarlos, sin generar revisiones")
    void tourIsPendingUntilSeen() throws Exception {
        String email = uniqueEmail();
        create(email, "{\"role\":\"CONSULTA\",\"scopeType\":\"GLOBAL\"}").andExpect(status().isCreated());
        setPassword(invitationToken(email)).andExpect(status().isNoContent());
        String bearer = "Bearer " + objectMapper.readTree(login(email, PASSWORD).andReturn().getResponse()
                .getContentAsString()).get("accessToken").asString();
        long revisions = auditRows(email);

        anonymous().perform(get("/v1/users/me").header("Authorization", bearer))
                .andExpect(jsonPath("$.pendingTours", hasSize(TourSection.values().length)));
        for (int i = 0; i < 2; i++) {
            anonymous().perform(put("/v1/users/me/tours/MENU").header("Authorization", bearer))
                    .andExpect(status().isNoContent());
        }
        anonymous().perform(get("/v1/users/me").header("Authorization", bearer))
                .andExpect(jsonPath("$.pendingTours", hasSize(TourSection.values().length - 1)))
                .andExpect(jsonPath("$.pendingTours", not(hasItem("MENU"))));
        anonymous().perform(put("/v1/users/me/tours/OTRA").header("Authorization", bearer))
                .andExpect(status().isBadRequest());
        anonymous().perform(delete("/v1/users/me/tours").header("Authorization", bearer))
                .andExpect(status().isNoContent());
        anonymous().perform(get("/v1/users/me").header("Authorization", bearer))
                .andExpect(jsonPath("$.pendingTours", hasSize(TourSection.values().length)));
        assertThat(auditRows(email)).isEqualTo(revisions);
    }

    private long auditRows(String email) {
        return jdbcTemplate.queryForObject("SELECT count(*) FROM usuario_aud WHERE correo = ?", Long.class, email);
    }
}
