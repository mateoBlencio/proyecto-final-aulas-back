package ar.edu.utn.frc.siga.auth;

import static ar.edu.utn.frc.siga.testsupport.TestImages.twoColors;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ar.edu.utn.frc.siga.AbstractIntegrationTest;
import ar.edu.utn.frc.siga.auth.model.SystemRole;
import ar.edu.utn.frc.siga.auth.repository.UserRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpMethod;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.ObjectMapper;

@DisplayName("photoVersion en usuarios (integración)")
class UserPhotoVersionApiIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private UserRepository userRepository;
    @Autowired
    private ObjectMapper objectMapper;

    @Test
    @DisplayName("photoVersion es nulo sin foto, coincide con el ETag al subirla y vuelve a nulo al quitarla")
    void photoVersionFollowsThePhoto() throws Exception {
        String email = "version" + System.nanoTime() + "@frc.utn.edu.ar";
        MockMvc owner = mockMvcAs(email, SystemRole.CONSULTA);
        long id = userRepository.findByEmailAndEnabledTrue(email).orElseThrow().getId();
        owner.perform(get("/v1/users/me")).andExpect(jsonPath("$.photoVersion").value(nullValue()));

        String uploaded = owner.perform(multipart(HttpMethod.PUT, "/v1/users/me/photo")
                        .file(new MockMultipartFile("file", "a.png", "image/png", twoColors("png", 300, 300))))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        long version = objectMapper.readTree(uploaded).get("photoVersion").asLong();

        String etag = owner.perform(get("/v1/users/{id}/photo", id)).andReturn().getResponse().getHeader("ETag");
        assertThat(etag).isEqualTo("\"" + version + "\"");
        mockMvc.perform(get("/v1/users").param("sort", "id,desc"))
                .andExpect(jsonPath("$.content[?(@.id == " + id + ")].photoVersion").value(contains(version)));

        owner.perform(delete("/v1/users/me/photo")).andExpect(status().isNoContent());

        owner.perform(get("/v1/users/me")).andExpect(jsonPath("$.photoVersion").value(nullValue()));
    }
}
