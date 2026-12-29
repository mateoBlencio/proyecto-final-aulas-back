package ar.edu.utn.frc.siga.auth;

import static ar.edu.utn.frc.siga.testsupport.TestImages.read;
import static ar.edu.utn.frc.siga.testsupport.TestImages.twoColors;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ar.edu.utn.frc.siga.AbstractIntegrationTest;
import ar.edu.utn.frc.siga.auth.model.SystemRole;
import ar.edu.utn.frc.siga.auth.repository.UserRepository;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpMethod;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

@DisplayName("Foto de perfil (integración)")
class ProfilePhotoApiIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private UserRepository userRepository;
    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private WebApplicationContext context;

    private record Person(MockMvc mvc, String email, long id) {
    }

    private Person person() {
        String email = "foto" + System.nanoTime() + "@frc.utn.edu.ar";
        MockMvc mvc = mockMvcAs(email, SystemRole.CONSULTA);
        return new Person(mvc, email, userRepository.findByEmailAndEnabledTrue(email).orElseThrow().getId());
    }

    private static void upload(Person person, byte[] content) throws Exception {
        person.mvc().perform(multipart(HttpMethod.PUT, "/v1/users/me/photo")
                        .file(new MockMultipartFile("file", "foto.png", "image/png", content)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(person.id()));
    }

    private List<String> auditDescriptions(Person person) {
        return jdbcTemplate.queryForList("""
                SELECT r.descripcion FROM usuario_aud a JOIN revinfo r ON r.rev = a.rev
                WHERE a.id_usuario = ? AND a.revtype = 1 ORDER BY a.rev
                """, String.class, person.id());
    }

    @Test
    @DisplayName("subir la foto propia y leerla desde otro usuario autenticado devuelve un JPEG de 256 px con caché privada")
    void uploadAndRead() throws Exception {
        Person owner = person();
        upload(owner, twoColors("png", 600, 300));

        MvcResult result = person().mvc().perform(get("/v1/users/{id}/photo", owner.id()))
                .andExpect(status().isOk())
                .andReturn();

        assertThat(result.getResponse().getContentType()).isEqualTo("image/jpeg");
        assertThat(result.getResponse().getHeader("Cache-Control")).contains("private", "no-cache");
        assertThat(result.getResponse().getHeader("ETag")).isNotBlank();
        assertThat(read(result.getResponse().getContentAsByteArray()).getWidth()).isEqualTo(256);
    }

    @Test
    @DisplayName("con If-None-Match vigente responde 304 sin cuerpo, y cambiar la foto cambia el ETag")
    void conditionalGet() throws Exception {
        Person owner = person();
        upload(owner, twoColors("png", 300, 300));
        String etag = owner.mvc().perform(get("/v1/users/{id}/photo", owner.id()))
                .andReturn().getResponse().getHeader("ETag");

        MvcResult cached = owner.mvc().perform(get("/v1/users/{id}/photo", owner.id()).header("If-None-Match", etag))
                .andExpect(status().isNotModified())
                .andReturn();
        assertThat(cached.getResponse().getContentAsByteArray()).isEmpty();

        Thread.sleep(5);
        upload(owner, twoColors("jpeg", 300, 300));
        owner.mvc().perform(get("/v1/users/{id}/photo", owner.id()).header("If-None-Match", etag))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("sin foto responde 404 con problem details en español")
    void missingPhoto() throws Exception {
        Person owner = person();

        owner.mvc().perform(get("/v1/users/{id}/photo", owner.id()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail").value("El usuario no tiene foto de perfil."));
        owner.mvc().perform(get("/v1/users/{id}/photo", 999_999_999L))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("sin autenticar no se puede ver, subir ni quitar una foto")
    void rejectsAnonymous() throws Exception {
        Person owner = person();
        upload(owner, twoColors("png", 300, 300));
        MockMvc anonymous = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();

        anonymous.perform(get("/v1/users/{id}/photo", owner.id())).andExpect(status().isUnauthorized());
        anonymous.perform(delete("/v1/users/me/photo")).andExpect(status().isUnauthorized());
        anonymous.perform(multipart(HttpMethod.PUT, "/v1/users/me/photo")
                        .file(new MockMultipartFile("file", "a.png", "image/png", twoColors("png", 10, 10))))
                .andExpect(status().isUnauthorized());

        owner.mvc().perform(get("/v1/users/{id}/photo", owner.id())).andExpect(status().isOk());
    }

    @Test
    @DisplayName("quitar la foto la borra; repetirlo responde 204 sin registrar otro cambio")
    void removePhoto() throws Exception {
        Person owner = person();
        upload(owner, twoColors("png", 300, 300));

        owner.mvc().perform(delete("/v1/users/me/photo")).andExpect(status().isNoContent());
        owner.mvc().perform(delete("/v1/users/me/photo")).andExpect(status().isNoContent());

        owner.mvc().perform(get("/v1/users/{id}/photo", owner.id())).andExpect(status().isNotFound());
        assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM usuario_foto WHERE id_usuario = ?",
                Long.class, owner.id())).isZero();
        assertThat(auditDescriptions(owner)).hasSize(2);
    }

    @Test
    @DisplayName("la auditoría registra quién cambió y quién quitó su foto, sin los bytes")
    void auditsChanges() throws Exception {
        Person owner = person();
        upload(owner, twoColors("png", 300, 300));
        owner.mvc().perform(delete("/v1/users/me/photo")).andExpect(status().isNoContent());

        List<String> descriptions = auditDescriptions(owner);

        assertThat(descriptions).hasSize(2);
        assertThat(descriptions.get(0)).startsWith("Cambio de foto de perfil").contains(owner.email());
        assertThat(descriptions.get(1)).startsWith("Eliminación de foto de perfil").contains(owner.email());
        mockMvc.perform(get("/v1/audit").param("user", owner.email()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].description").value(descriptions.get(1)));
        assertThat(jdbcTemplate.queryForObject(
                "SELECT count(*) FROM information_schema.tables WHERE table_name = 'usuario_foto_aud'",
                Long.class)).isZero();
    }

    @Test
    @DisplayName("archivo ausente, formato inválido y exceso de tamaño responden problem details en español")
    void rejectsInvalidUploads() throws Exception {
        Person owner = person();

        owner.mvc().perform(multipart(HttpMethod.PUT, "/v1/users/me/photo"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Elegí una imagen para subir."));
        owner.mvc().perform(multipart(HttpMethod.PUT, "/v1/users/me/photo")
                        .file(new MockMultipartFile("file", "a.png", "image/png", "<svg/>".getBytes())))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("La foto tiene que ser una imagen JPEG o PNG."));
        owner.mvc().perform(multipart(HttpMethod.PUT, "/v1/users/me/photo")
                        .file(new MockMultipartFile("file", "a.jpg", "image/jpeg", new byte[2 * 1024 * 1024 + 1])))
                .andExpect(status().is(413))
                .andExpect(jsonPath("$.detail").value("La foto no puede superar los 2 MB."));
        owner.mvc().perform(get("/v1/users/{id}/photo", owner.id())).andExpect(status().isNotFound());
    }
}
