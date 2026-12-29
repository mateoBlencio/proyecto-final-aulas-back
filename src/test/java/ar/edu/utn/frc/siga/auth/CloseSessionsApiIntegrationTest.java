package ar.edu.utn.frc.siga.auth;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ar.edu.utn.frc.siga.AbstractIntegrationTest;
import ar.edu.utn.frc.siga.auth.model.SystemRole;
import ar.edu.utn.frc.siga.auth.repository.UserRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.ObjectMapper;

@DisplayName("Cierre de sesiones de un usuario (integración)")
class CloseSessionsApiIntegrationTest extends AbstractIntegrationTest {

    private static final String PASSWORD = "clave-segura-2026";

    @Autowired
    private WebApplicationContext context;
    @Autowired
    private PasswordEncoder passwordEncoder;
    @Autowired
    private JdbcTemplate jdbcTemplate;
    @Autowired
    private ObjectMapper objectMapper;
    @Autowired
    private UserRepository userRepository;

    private record Person(long id, String email) {
    }

    private Person person() throws Exception {
        String email = "sesiones" + System.nanoTime() + "@frc.utn.edu.ar";
        String body = mockMvc.perform(post("/v1/users").contentType(MediaType.APPLICATION_JSON).content("""
                        {"email":"%s","firstName":"Ana","lastName":"Sesiones"}
                        """.formatted(email)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        jdbcTemplate.update("UPDATE usuario SET password_hash = ? WHERE correo = ?", passwordEncoder.encode(PASSWORD), email);
        return new Person(objectMapper.readTree(body).get("id").asLong(), email);
    }

    private ResultActions anonymousPost(String path, String body) throws Exception {
        return MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build()
                .perform(post(path).contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private String login(Person person) throws Exception {
        String body = anonymousPost("/auth/login", """
                {"email":"%s","password":"%s"}
                """.formatted(person.email(), PASSWORD))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(body).get("refreshToken").asString();
    }

    private ResultActions refresh(String refreshToken) throws Exception {
        return anonymousPost("/auth/refresh", """
                {"refreshToken":"%s"}
                """.formatted(refreshToken));
    }

    @Test
    @DisplayName("AUTH-RN-04: cierra todas las sesiones del usuario, no las ajenas, y lo deja habilitado para volver a ingresar")
    void closesEverySessionWithoutDisabling() throws Exception {
        Person target = person();
        Person other = person();
        String first = login(target);
        String second = login(target);
        String unrelated = login(other);

        mockMvc.perform(delete("/v1/users/{id}/sessions", target.id())).andExpect(status().isNoContent());

        refresh(first).andExpect(status().isUnauthorized());
        refresh(second).andExpect(status().isUnauthorized());
        refresh(unrelated).andExpect(status().isOk());
        assertThat(userRepository.findById(target.id()).orElseThrow().getEnabled()).isTrue();
        refresh(login(target)).andExpect(status().isOk());
    }

    @Test
    @DisplayName("AUTH-RN-04: el cierre de sesiones queda en la auditoría con quién lo hizo y a quién")
    void isAudited() throws Exception {
        Person target = person();

        mockMvc.perform(delete("/v1/users/{id}/sessions", target.id())).andExpect(status().isNoContent());

        mockMvc.perform(get("/v1/audit").param("entityType", "Usuario"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].description").value(startsWith("Cierre de sesiones de usuario")))
                .andExpect(jsonPath("$.content[0].description").value(containsString(target.email())))
                .andExpect(jsonPath("$.content[0].user").value("integration-test@frc.utn.edu.ar"))
                .andExpect(jsonPath("$.content[0].changes[*].label").value(hasItem("Cierre de sesiones")));
    }

    @Test
    @DisplayName("AUTH-RN-04: un Administrador no puede cerrar sus propias sesiones por esta vía: 400 y siguen abiertas")
    void cannotCloseOwnSessions() throws Exception {
        Person target = person();
        String session = login(target);
        MockMvc self = mockMvcAs(target.email(), SystemRole.ADMINISTRADOR);

        self.perform(delete("/v1/users/{id}/sessions", target.id()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("User domain error"));

        refresh(session).andExpect(status().isOk());
        assertThat(userRepository.findById(target.id()).orElseThrow().getSessionsClosedAt()).isNull();
    }

    @Test
    @DisplayName("AUTH-RN-04: sin PERM_USER_MANAGE responde 403 y la sesión sigue abierta; un usuario inexistente, 404")
    void requiresPermissionAndExistingUser() throws Exception {
        Person target = person();
        String session = login(target);
        MockMvc reader = mockMvcAs("lector-sesiones@frc.utn.edu.ar", SystemRole.CONSULTA);

        reader.perform(delete("/v1/users/{id}/sessions", target.id())).andExpect(status().isForbidden());
        refresh(session).andExpect(status().isOk());

        mockMvc.perform(delete("/v1/users/{id}/sessions", 999_999_999L))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail").value("No existe el usuario 999999999."));
    }
}
