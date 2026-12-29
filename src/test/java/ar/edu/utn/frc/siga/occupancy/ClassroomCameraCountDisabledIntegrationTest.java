package ar.edu.utn.frc.siga.occupancy;

import ar.edu.utn.frc.siga.AbstractIntegrationTest;
import ar.edu.utn.frc.siga.space.model.Classroom;
import ar.edu.utn.frc.siga.testsupport.IntegrationTestData;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// Sin mock de CameraCountService: el perfil integration tiene siga.camera-count.enabled=false.
@Import(IntegrationTestData.class)
@DisplayName("Cámara del aula API con el conteo deshabilitado (integración, servicio real)")
class ClassroomCameraCountDisabledIntegrationTest extends AbstractIntegrationTest {

    private static final String USER = "camuser_off";
    private static final String PASSWORD = "s3cr3tpass_off";
    private static final String URL = "rtsp://" + USER + ":" + PASSWORD + "@172.16.1.30:554/Streaming/Channels/101";

    @Autowired
    private IntegrationTestData data;
    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    @DisplayName("conteo manual y estado del servicio: 503 sin filtrar la URL ni guardar mediciones")
    void countAndHealthAreUnavailable() throws Exception {
        Classroom classroom = data.aula(data.edificio());
        long id = classroom.getId();
        mockMvc.perform(post("/v1/classrooms/{id}/camera", id).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"rtspUrl\":\"" + URL + "\",\"allowUnverified\":true,\"currentPassword\":\"integration-test-fixture-password\"}"))
                .andExpect(status().isCreated());
        int before = measurements();

        String count = mockMvc.perform(post("/v1/classrooms/{id}/camera/count", id))
                .andExpect(status().isServiceUnavailable())
                .andReturn().getResponse().getContentAsString();
        mockMvc.perform(get("/v1/classroom-cameras/service-health"))
                .andExpect(status().isServiceUnavailable());

        assertThat(count).doesNotContain(USER, PASSWORD);
        assertThat(measurements()).isEqualTo(before);
    }

    private int measurements() {
        return jdbcTemplate.queryForObject("SELECT count(*) FROM medicion_camara", Integer.class);
    }
}
