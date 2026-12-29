package ar.edu.utn.frc.siga.auth;

import static ar.edu.utn.frc.siga.testsupport.TestImages.twoColors;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ar.edu.utn.frc.siga.AbstractIntegrationTest;
import ar.edu.utn.frc.siga.auth.model.SystemRole;
import ar.edu.utn.frc.siga.auth.repository.UserRepository;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

@DisplayName("Avatar elegido en el perfil (integración)")
class AvatarApiIntegrationTest extends AbstractIntegrationTest {

    private static final String AVATAR = "/v1/users/me/avatar";
    private static final String PHOTO = "/v1/users/me/photo";

    @Autowired
    private UserRepository userRepository;
    @Autowired
    private JdbcTemplate jdbc;

    private String email;
    private MockMvc owner;
    private long id;

    @BeforeEach
    void person() {
        email = "avatar" + System.nanoTime() + "@frc.utn.edu.ar";
        owner = mockMvcAs(email, SystemRole.CONSULTA);
        id = userRepository.findByEmailAndEnabledTrue(email).orElseThrow().getId();
    }

    private ResultActions choose(String style, String seed) throws Exception {
        return owner.perform(put(AVATAR).contentType(MediaType.APPLICATION_JSON)
                .content("{\"style\":\"" + style + "\",\"seed\":\"" + seed + "\"}"));
    }

    private ResultActions upload() throws Exception {
        return owner.perform(multipart(HttpMethod.PUT, PHOTO)
                .file(new MockMultipartFile("file", "a.png", "image/png", twoColors("png", 300, 300))));
    }

    private int photos() {
        return jdbc.queryForObject("SELECT count(*) FROM usuario_foto WHERE id_usuario = ?", Integer.class, id);
    }

    @ParameterizedTest
    @ValueSource(strings = {"planets", "constellation", "shapes", "waves", "glass", "squircles", "patchwork",
            "landscape", "skyline", "cats", "dogs", "bears", "jonna", "open-peeps"})
    @DisplayName("acepta las catorce colecciones y devuelve la elección en la cuenta y en el listado de usuarios")
    void choosesAnyStyle(String style) throws Exception {
        choose(style, "a8f3c1").andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(id))
                .andExpect(jsonPath("$.avatar.style").value(style))
                .andExpect(jsonPath("$.avatar.seed").value("a8f3c1"));

        owner.perform(get("/v1/users/me")).andExpect(jsonPath("$.avatar.style").value(style));
        mockMvc.perform(get("/v1/users").param("sort", "id,desc"))
                .andExpect(jsonPath("$.content[?(@.id == " + id + ")].avatar.style").value(contains(style)));
    }

    @Test
    @DisplayName("la foto y el avatar se reemplazan entre sí")
    void photoAndAvatarExcludeEachOther() throws Exception {
        upload().andExpect(status().isOk());

        choose("cats", "x").andExpect(jsonPath("$.photoVersion").value(nullValue()));
        assertThat(photos()).isZero();
        owner.perform(get("/v1/users/{id}/photo", id)).andExpect(status().isNotFound());

        upload().andExpect(status().isOk())
                .andExpect(jsonPath("$.avatar").value(nullValue()))
                .andExpect(jsonPath("$.photoVersion").isNumber());
        assertThat(photos()).isEqualTo(1);
    }

    @Test
    @DisplayName("quitar vuelve a las iniciales y la auditoría distingue el avatar de la foto")
    void removeGoesBackToInitials() throws Exception {
        choose("dogs", "x").andExpect(status().isOk());
        owner.perform(delete(PHOTO)).andExpect(status().isNoContent());
        owner.perform(delete(PHOTO)).andExpect(status().isNoContent());

        owner.perform(get("/v1/users/me"))
                .andExpect(jsonPath("$.avatar").value(nullValue()))
                .andExpect(jsonPath("$.photoVersion").value(nullValue()));
        List<String> descriptions = jdbc.queryForList("SELECT r.descripcion FROM usuario_aud a JOIN revinfo r "
                + "ON r.rev = a.rev WHERE a.id_usuario = ? AND a.revtype = 1 ORDER BY a.rev", String.class, id);
        assertThat(descriptions).hasSize(2);
        assertThat(descriptions.get(0)).startsWith("Cambio de avatar");
        assertThat(descriptions.get(1)).startsWith("Eliminación de avatar");
    }

    @Test
    @DisplayName("la auditoría trae el avatar de quien hizo el cambio")
    void auditCarriesTheActorsAvatar() throws Exception {
        choose("bears", "oso").andExpect(status().isOk());

        mockMvc.perform(get("/v1/audit").param("user", email))
                .andExpect(jsonPath("$.content[0].userId").value(id))
                .andExpect(jsonPath("$.content[0].avatar.style").value("bears"))
                .andExpect(jsonPath("$.content[0].avatar.seed").value("oso"))
                .andExpect(jsonPath("$.content[0].photoVersion").value(nullValue()));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "con espacio", "ñandú", "<svg>", "a/b"})
    @DisplayName("una semilla vacía o con otros caracteres da 400 en ese campo")
    void rejectsBadSeed(String seed) throws Exception {
        choose("planets", seed).andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors.seed").exists());
    }

    @Test
    @DisplayName("estilo desconocido, ausente o semilla de más de 64 da 400 y no cambia nada")
    void rejectsBadStyleAndLongSeed() throws Exception {
        choose("PLANETS", "x").andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors.style").exists());
        choose("robots", "x").andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors.style").exists());
        owner.perform(put(AVATAR).contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.style").exists())
                .andExpect(jsonPath("$.errors.seed").exists());
        choose("planets", "x".repeat(65)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.seed").exists());
        choose("planets", "x".repeat(64)).andExpect(status().isOk());
    }
}
