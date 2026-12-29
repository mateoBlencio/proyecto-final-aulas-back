package ar.edu.utn.frc.siga.auth;

import org.springframework.security.crypto.password.PasswordEncoder;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ar.edu.utn.frc.siga.AbstractIntegrationTest;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@DisplayName("Último ingreso (integración)")
class LastLoginApiIntegrationTest extends AbstractIntegrationTest {

    private static final String PASSWORD = "clave-segura-2026";

    @Autowired
    private WebApplicationContext context;
    @Autowired
    private PasswordEncoder passwordEncoder;
    @Autowired
    private ObjectMapper objectMapper;
    @Autowired
    private JdbcTemplate jdbcTemplate;

    private MockMvc anonymous() {
        return MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    private long createUser(String email) throws Exception {
        String body = mockMvc.perform(post("/v1/users").contentType(MediaType.APPLICATION_JSON).content("""
                        {"email":"%s","firstName":"Ana","lastName":"Ingreso"}
                        """.formatted(email)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.lastLoginAt").value(nullValue()))
                .andReturn().getResponse().getContentAsString();
        jdbcTemplate.update("UPDATE usuario SET password_hash = ? WHERE correo = ?", passwordEncoder.encode(PASSWORD), email);
        return objectMapper.readTree(body).get("id").asLong();
    }

    private JsonNode send(String path, String body) throws Exception {
        return objectMapper.readTree(anonymous()
                .perform(post(path).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
    }

    private Instant lastLoginOf(long id) throws Exception {
        String body = mockMvc.perform(get("/v1/users").param("sort", "id,desc"))
                .andReturn().getResponse().getContentAsString();
        for (JsonNode user : objectMapper.readTree(body).get("content")) {
            if (user.get("id").asLong() == id) {
                JsonNode value = user.get("lastLoginAt");
                return value.isNull() ? null : Instant.parse(value.asString());
            }
        }
        throw new AssertionError("Usuario ausente del listado: " + id);
    }

    private long auditRows(long id) {
        return jdbcTemplate.queryForObject("SELECT count(*) FROM usuario_aud WHERE id_usuario = ?", Long.class, id);
    }

    @Test
    @DisplayName("el ingreso con credenciales actualiza lastLoginAt sin generar revisiones; el refresh no lo cambia")
    void loginUpdatesLastLogin() throws Exception {
        String email = "ingreso" + System.nanoTime() + "@frc.utn.edu.ar";
        long id = createUser(email);
        long revisions = auditRows(id);
        Instant before = Instant.now().minus(1, ChronoUnit.SECONDS);

        JsonNode session = send("/auth/login", """
                {"email":"%s","password":"%s"}
                """.formatted(email, PASSWORD));

        Instant logged = lastLoginOf(id);
        assertThat(logged).isBetween(before, Instant.now().plus(1, ChronoUnit.SECONDS));
        assertThat(auditRows(id)).isEqualTo(revisions);

        send("/auth/refresh", """
                {"refreshToken":"%s"}
                """.formatted(session.get("refreshToken").asString()));
        assertThat(lastLoginOf(id)).isEqualTo(logged);

        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .patch("/v1/users/{id}/enabled", id)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"enabled\":false}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.lastLoginAt").isNotEmpty());
    }

    @Test
    @DisplayName("un ingreso fallido no actualiza lastLoginAt")
    void failedLoginKeepsLastLogin() throws Exception {
        String email = "fallido" + System.nanoTime() + "@frc.utn.edu.ar";
        long id = createUser(email);

        anonymous().perform(post("/auth/login").contentType(MediaType.APPLICATION_JSON).content("""
                        {"email":"%s","password":"otra-clave-larga"}
                        """.formatted(email)))
                .andExpect(status().isUnauthorized());

        assertThat(lastLoginOf(id)).isNull();
    }
}
