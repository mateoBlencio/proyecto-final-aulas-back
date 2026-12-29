package ar.edu.utn.frc.siga.occupancy;

import ar.edu.utn.frc.siga.AbstractIntegrationTest;
import ar.edu.utn.frc.siga.auth.model.SystemRole;
import ar.edu.utn.frc.siga.cameracount.dto.response.CameraCountHealthResponseDto;
import ar.edu.utn.frc.siga.cameracount.dto.response.CameraCountResponseDto;
import ar.edu.utn.frc.siga.cameracount.dto.response.CameraProbeResponseDto;
import ar.edu.utn.frc.siga.cameracount.exception.CameraCountUnauthorizedException;
import ar.edu.utn.frc.siga.cameracount.exception.CameraCountFailedException;
import ar.edu.utn.frc.siga.cameracount.exception.CameraCountUnavailableException;
import ar.edu.utn.frc.siga.cameracount.exception.InvalidCameraUrlException;
import ar.edu.utn.frc.siga.cameracount.model.CameraCountStatus;
import ar.edu.utn.frc.siga.cameracount.model.CameraProbeFailure;
import ar.edu.utn.frc.siga.cameracount.service.CameraCountService;
import ar.edu.utn.frc.siga.common.security.ScopeType;
import ar.edu.utn.frc.siga.occupancy.model.ClassroomCamera;
import ar.edu.utn.frc.siga.occupancy.repository.ClassroomCameraRepository;
import ar.edu.utn.frc.siga.space.model.Building;
import ar.edu.utn.frc.siga.space.model.Classroom;
import ar.edu.utn.frc.siga.testsupport.IntegrationTestData;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@Import(IntegrationTestData.class)
@ExtendWith(OutputCaptureExtension.class)
@DisplayName("Cámara del aula API (integración, CameraCountService mockeado)")
class ClassroomCameraApiIntegrationTest extends AbstractIntegrationTest {

    private static final String CAMERA = "/v1/classrooms/{id}/camera";
    private static final String CAMERAS = "/v1/classroom-cameras";
    private static final String USER = "camuser_zq";
    private static final String PASSWORD = "s3cr3tpass_zq";
    private static final String PATH = "Streaming/Channels/101";
    private static final String URL = "rtsp://" + USER + ":" + PASSWORD + "@172.16.1.10:554/" + PATH;
    private static final String OTHER_URL = "rtsp://" + USER + ":" + PASSWORD + "@172.16.1.20:554/" + PATH;
    private static final String MASKED = "rtsp://***@172.16.1.10:554/...";

    @MockitoBean
    private CameraCountService cameraCountService;

    @Autowired
    private IntegrationTestData data;
    @Autowired
    private JdbcTemplate jdbcTemplate;
    @Autowired
    private ObjectMapper objectMapper;
    @Autowired
    private ClassroomCameraRepository cameraRepository;
    @Autowired
    private ApplicationContext applicationContext;
    @Autowired
    private WebApplicationContext webContext;

    private Building building;
    private Classroom classroom;

    @BeforeEach
    void seed() {
        building = data.edificio();
        classroom = data.aula(building);
        cameraConnects();
    }

    private void cameraConnects() {
        doReturn(new CameraProbeResponseDto(true, 1920, 1080, null, 100L))
                .when(cameraCountService).probe(anyString());
    }

    private static final String CONFIRMATION = "\"currentPassword\":\"integration-test-fixture-password\"";

    private static MockHttpServletRequestBuilder deleteCamera(long id) {
        return deleteCamera(id, "{" + CONFIRMATION + "}");
    }

    private static MockHttpServletRequestBuilder deleteCamera(long id, String json) {
        return delete(CAMERA, id).contentType(MediaType.APPLICATION_JSON).content(json);
    }

    private MockMvc buildingAdminOf(Building target) {
        return mockMvcAsScoped("admin-camara-" + target.getId() + "@frc.utn.edu.ar", SystemRole.ADMINISTRADOR,
                ScopeType.BUILDING, target.getId());
    }

    private static String body(String url) {
        return "{\"rtspUrl\":\"" + url + "\"," + CONFIRMATION + "}";
    }

    private static String unverifiedBody(String url) {
        return "{\"rtspUrl\":\"" + url + "\",\"allowUnverified\":true," + CONFIRMATION + "}";
    }

    private static MockHttpServletRequestBuilder postCamera(long id, String json) {
        return post(CAMERA, id).contentType(MediaType.APPLICATION_JSON).content(json);
    }

    private static MockHttpServletRequestBuilder putCamera(long id, String json) {
        return put(CAMERA, id).contentType(MediaType.APPLICATION_JSON).content(json);
    }

    private String perform(MockMvc client, MockHttpServletRequestBuilder request, int expectedStatus)
            throws Exception {
        String response = client.perform(request).andExpect(status().is(expectedStatus))
                .andReturn().getResponse().getContentAsString();
        assertThat(response).doesNotContain(USER, PASSWORD, PATH);
        return response;
    }

    private int rows(long classroomId) {
        return jdbcTemplate.queryForObject("SELECT count(*) FROM aula_camara WHERE id_aula = ?", Integer.class,
                classroomId);
    }

    private String storedUrl(long classroomId) {
        return jdbcTemplate.queryForObject("SELECT url_cifrada FROM aula_camara WHERE id_aula = ?", String.class,
                classroomId);
    }

    private String decrypted(long classroomId) {
        return ReflectionTestUtils.invokeMethod(applicationContext.getBean("cameraUrlCipher"), "decrypt",
                classroomId, storedUrl(classroomId));
    }

    private List<Integer> auditTypes(long classroomId) {
        return jdbcTemplate.queryForList("SELECT revtype FROM aula_camara_aud WHERE id_aula = ? ORDER BY rev",
                Integer.class, classroomId);
    }

    private List<Long> listedIds(MockMvc client) throws Exception {
        List<Long> ids = new ArrayList<>();
        objectMapper.readTree(perform(client, get(CAMERAS), 200))
                .forEach(node -> ids.add(node.get("classroomId").asLong()));
        return ids;
    }

    private static final String COUNT = CAMERA + "/count";
    private static final String HEALTH = CAMERAS + "/service-health";

    private static MockHttpServletRequestBuilder postCount(long id) {
        return post(COUNT, id);
    }

    private void cameraCounts() {
        doReturn(new CameraCountResponseDto(CameraCountStatus.OK, 12, 12.4, 5, 5, Instant.now(), 900L, "modelo"))
                .when(cameraCountService).count(anyString(), anyInt(), anyString());
    }

    private int measurements() {
        return jdbcTemplate.queryForObject("SELECT count(*) FROM medicion_camara", Integer.class);
    }

    private MockMvc auxiliarOf(Building target) {
        return mockMvcAsScoped("aux-camara-" + target.getId() + "@frc.utn.edu.ar", SystemRole.AUXILIAR_AULICO,
                ScopeType.BUILDING, target.getId());
    }

    @Test
    @DisplayName("alta, consulta, edición y baja: la URL viaja enmascarada y se guarda cifrada")
    void fullLifecycle() throws Exception {
        long id = classroom.getId();

        JsonNode created = objectMapper.readTree(perform(mockMvc, postCamera(id, body(URL)), 201));
        assertThat(created.get("classroomId").asLong()).isEqualTo(id);
        assertThat(created.get("roomNumber").asInt()).isEqualTo(classroom.getRoomNumber());
        assertThat(created.get("buildingId").asLong()).isEqualTo(building.getId());
        assertThat(created.get("buildingName").asText()).isEqualTo(building.getName());
        assertThat(created.get("maskedUrl").asText()).isEqualTo(MASKED);
        assertThat(created.get("connectionVerified").asBoolean()).isTrue();
        assertThat(storedUrl(id)).startsWith("v1:").doesNotContain(USER, PASSWORD, PATH);
        assertThat(decrypted(id)).isEqualTo(URL);

        perform(mockMvc, get(CAMERA, id), 200);
        assertThat(listedIds(mockMvc)).contains(id);

        JsonNode edited = objectMapper.readTree(perform(mockMvc, putCamera(id, body(OTHER_URL)), 200));
        assertThat(edited.get("maskedUrl").asText()).isEqualTo("rtsp://***@172.16.1.20:554/...");
        assertThat(Instant.parse(edited.get("urlUpdatedAt").asText()))
                .isAfter(Instant.parse(created.get("urlUpdatedAt").asText()));
        assertThat(decrypted(id)).isEqualTo(OTHER_URL);

        perform(mockMvc, deleteCamera(id), 204);
        assertThat(rows(id)).isZero();
        perform(mockMvc, get(CAMERA, id), 404);
        assertThat(listedIds(mockMvc)).doesNotContain(id);
    }

    @Test
    @DisplayName("la prueba de conexión corre sin transacción activa, en alta y edición")
    void probeRunsOutsideAnyTransaction() throws Exception {
        List<Boolean> transactionActive = new ArrayList<>();
        when(cameraCountService.probe(anyString())).thenAnswer(invocation -> {
            transactionActive.add(TransactionSynchronizationManager.isActualTransactionActive());
            return new CameraProbeResponseDto(true, 1920, 1080, null, 100L);
        });

        perform(mockMvc, postCamera(classroom.getId(), body(URL)), 201);
        perform(mockMvc, putCamera(classroom.getId(), body(OTHER_URL)), 200);

        assertThat(transactionActive).containsExactly(false, false);
    }

    @Test
    @DisplayName("alta repetida 409; edición, consulta y baja sin cámara 404 sin probar")
    void duplicatedAndMissingCamera() throws Exception {
        long id = classroom.getId();

        perform(mockMvc, putCamera(id, body(URL)), 404);
        perform(mockMvc, get(CAMERA, id), 404);
        perform(mockMvc, deleteCamera(id), 404);
        verify(cameraCountService, never()).probe(anyString());

        perform(mockMvc, postCamera(id, body(URL)), 201);
        perform(mockMvc, postCamera(id, body(OTHER_URL)), 409);
        assertThat(decrypted(id)).isEqualTo(URL);
    }

    @Test
    @DisplayName("aula inexistente: 404 en las cuatro operaciones")
    void unknownClassroom() throws Exception {
        long id = 987654321L;

        perform(mockMvc, get(CAMERA, id), 404);
        perform(mockMvc, postCamera(id, body(URL)), 404);
        perform(mockMvc, putCamera(id, body(URL)), 404);
        perform(mockMvc, deleteCamera(id), 404);
    }

    @Test
    @DisplayName("si otra alta se guarda durante la prueba: 409 y queda la primera")
    void concurrentAddDuringProbe() throws Exception {
        long id = classroom.getId();
        when(cameraCountService.probe(anyString())).thenAnswer(invocation -> {
            cameraRepository.saveAndFlush(ClassroomCamera.builder().classroomId(id).encryptedUrl("v1:otra")
                    .maskedUrl("rtsp://***@otra/...").connectionVerified(true).urlUpdatedAt(Instant.now()).build());
            return new CameraProbeResponseDto(true, 1920, 1080, null, 100L);
        });

        perform(mockMvc, postCamera(id, body(URL)), 409);

        assertThat(storedUrl(id)).isEqualTo("v1:otra");
    }

    @Test
    @DisplayName("la cámara no conecta: 422 sin fila, aun con allowUnverified")
    void notConnecting() throws Exception {
        long id = classroom.getId();
        when(cameraCountService.probe(anyString()))
                .thenReturn(new CameraProbeResponseDto(false, null, null, CameraProbeFailure.NO_FRAME, 100L));

        for (String json : List.of(body(URL), unverifiedBody(URL))) {
            JsonNode problem = objectMapper.readTree(perform(mockMvc, postCamera(id, json), 422));
            assertThat(problem.get("code").asText()).isEqualTo("CAMERA_NOT_CONNECTING");
            assertThat(problem.get("failure").asText()).isEqualTo("NO_FRAME");
        }

        assertThat(rows(id)).isZero();
    }

    @Test
    @DisplayName("URL rechazada por el servicio: 422 sin fila")
    void rejectedByService() throws Exception {
        when(cameraCountService.probe(anyString())).thenThrow(new InvalidCameraUrlException("rechazada"));

        perform(mockMvc, postCamera(classroom.getId(), unverifiedBody(URL)), 422);

        assertThat(rows(classroom.getId())).isZero();
    }

    @Test
    @DisplayName("servicio caído: 503 sin fila y con Retry-After; con allowUnverified se guarda sin verificar")
    void serviceDown() throws Exception {
        long id = classroom.getId();
        when(cameraCountService.probe(anyString()))
                .thenThrow(CameraCountUnavailableException.retryAfter("caído", "10"));

        mockMvc.perform(postCamera(id, body(URL)))
                .andExpect(status().isServiceUnavailable())
                .andExpect(header().string("Retry-After", "10"))
                .andExpect(jsonPath("$.code").value("CAMERA_PROBE_UNAVAILABLE"));
        assertThat(rows(id)).isZero();

        mockMvc.perform(postCamera(id, unverifiedBody(URL)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.connectionVerified").value(false));
    }

    @Test
    @DisplayName("servicio con respuesta inesperada en una edición: 503 y queda la URL anterior")
    void failedProbeKeepsPreviousUrl() throws Exception {
        long id = classroom.getId();
        perform(mockMvc, postCamera(id, body(URL)), 201);
        when(cameraCountService.probe(anyString())).thenThrow(new CameraCountFailedException("500"));

        perform(mockMvc, putCamera(id, body(OTHER_URL)), 503);

        assertThat(decrypted(id)).isEqualTo(URL);
    }

    @Test
    @DisplayName("URL sin credenciales o ausente: 400 sin probar")
    void invalidBody() throws Exception {
        for (String json : List.of("{}", body("rtsp://172.16.1.10:554/" + PATH),
                body("http://" + USER + ":" + PASSWORD + "@172.16.1.10/x"))) {
            perform(mockMvc, postCamera(classroom.getId(), json), 400);
        }

        verify(cameraCountService, never()).probe(anyString());
    }

    @Test
    @DisplayName("AUTH-RN-02: el Administrador de edificio opera en el suyo, el listado trae solo las suyas ordenadas, y en otro recibe 403")
    void buildingAdministratorIsLimitedToItsBuilding() throws Exception {
        int number = (int) IntegrationTestData.nextSeq();
        Classroom second = data.aulaConNumero(number + 2, building, data.tipoAulaPorDefecto(), 40);
        Classroom first = data.aulaConNumero(number + 1, building, data.tipoAulaPorDefecto(), 40);
        Building otherBuilding = data.edificio();
        Classroom foreign = data.aula(otherBuilding);
        perform(mockMvc, postCamera(foreign.getId(), body(URL)), 201);
        clearInvocations(cameraCountService);
        MockMvc auxiliar = buildingAdminOf(building);

        perform(auxiliar, get(CAMERA, foreign.getId()), 403);
        perform(auxiliar, postCamera(foreign.getId(), body(OTHER_URL)), 403);
        perform(auxiliar, putCamera(foreign.getId(), body(OTHER_URL)), 403);
        perform(auxiliar, deleteCamera(foreign.getId()), 403);
        verify(cameraCountService, never()).probe(anyString());
        assertThat(decrypted(foreign.getId())).isEqualTo(URL);

        perform(auxiliar, postCamera(second.getId(), body(URL)), 201);
        perform(auxiliar, postCamera(first.getId(), body(URL)), 201);
        perform(auxiliar, get(CAMERA, first.getId()), 200);
        perform(auxiliar, putCamera(first.getId(), body(OTHER_URL)), 200);
        assertThat(listedIds(auxiliar)).containsExactly(first.getId(), second.getId());
        perform(auxiliar, deleteCamera(first.getId()), 204);
    }

    @ParameterizedTest
    @EnumSource(value = SystemRole.class, names = {"AUXILIAR_AULICO", "CONSULTA"})
    @DisplayName("AUTH-RN-01: Auxiliar y Consulta no ven ni cambian cámaras, tampoco en su edificio")
    void onlyAdministratorsReachCameras(SystemRole role) throws Exception {
        long id = classroom.getId();
        perform(mockMvc, postCamera(id, body(URL)), 201);
        clearInvocations(cameraCountService);
        MockMvc client = mockMvcAsScoped(role.name().toLowerCase(java.util.Locale.ROOT) + "-camara-" + building.getId() + "@frc.utn.edu.ar", role,
                ScopeType.BUILDING, building.getId());

        perform(client, get(CAMERA, id), 403);
        perform(client, get(CAMERAS), 403);
        perform(client, postCamera(id, body(OTHER_URL)), 403);
        perform(client, putCamera(id, body(OTHER_URL)), 403);
        perform(client, deleteCamera(id), 403);
        verify(cameraCountService, never()).probe(anyString());
        assertThat(decrypted(id)).isEqualTo(URL);
    }

    @Test
    @DisplayName("AUTH-RN-06: sin la contraseña propia no se agrega, cambia ni quita una cámara")
    void changesRequireOwnPassword() throws Exception {
        long id = classroom.getId();
        MockMvc client = buildingAdminOf(building);
        String wrong = "\"currentPassword\":\"otra-clave\"";
        String wrongBody = "{\"rtspUrl\":\"" + URL + "\"," + wrong + "}";

        perform(client, postCamera(id, "{\"rtspUrl\":\"" + URL + "\"}"), 400);
        client.perform(postCamera(id, wrongBody)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.currentPassword").exists());
        assertThat(rows(id)).isZero();
        verify(cameraCountService, never()).probe(anyString());

        perform(client, postCamera(id, body(URL)), 201);
        perform(client, putCamera(id, wrongBody), 400);
        perform(client, deleteCamera(id, "{" + wrong + "}"), 400);
        perform(client, deleteCamera(id, "{}"), 400);
        assertThat(decrypted(id)).isEqualTo(URL);
    }

    @Test
    @DisplayName("AUTH-RN-06: las contraseñas incorrectas suman al bloqueo por intentos")
    void wrongPasswordsAreRateLimited() throws Exception {
        MockMvc client = buildingAdminOf(building);
        int status = 0;
        for (int attempt = 0; attempt < 30 && status != 429; attempt++) {
            status = client.perform(deleteCamera(classroom.getId(), "{\"currentPassword\":\"otra-clave\"}")
                    .with(request -> {
                        request.setRemoteAddr("10.9.9.9");
                        return request;
                    }))
                    .andReturn().getResponse().getStatus();
        }

        assertThat(status).isEqualTo(429);
    }

    @Test
    @DisplayName("sin token no se accede a ninguna ruta")
    void anonymousIsRejected() throws Exception {
        MockMvc anonymous = MockMvcBuilders.webAppContextSetup(webContext).apply(springSecurity()).build();

        perform(anonymous, get(CAMERAS), 401);
        perform(anonymous, get(CAMERA, classroom.getId()), 401);
        perform(anonymous, postCamera(classroom.getId(), body(URL)), 401);
    }

    @Test
    @DisplayName("auditoría: alta, edición y baja dejan revisiones 0, 1 y 2, sin columnas de URL, con usuario y fecha")
    void auditTrail() throws Exception {
        long id = classroom.getId();
        perform(mockMvc, postCamera(id, body(URL)), 201);
        // Mismo resultado de la prueba: lo único que cambia es la URL.
        perform(mockMvc, putCamera(id, body(OTHER_URL)), 200);
        perform(mockMvc, deleteCamera(id), 204);

        assertThat(auditTypes(id)).containsExactly(0, 1, 2);
        assertThat(jdbcTemplate.queryForList(
                "SELECT column_name FROM information_schema.columns WHERE table_name = 'aula_camara_aud'",
                String.class))
                .containsExactlyInAnyOrder("id_aula", "rev", "revtype", "conexion_verificada", "url_actualizada_en");

        JsonNode history = objectMapper.readTree(
                perform(mockMvc, get("/v1/audit/entities/{type}/{id}", "Cámara de aula", id), 200));
        assertThat(history.get("content")).hasSize(3);
        List<String> descriptions = new ArrayList<>();
        history.get("content").forEach(entry -> {
            assertThat(entry.get("user").asText()).isEqualTo("integration-test@frc.utn.edu.ar");
            assertThat(entry.get("date").asText()).isNotBlank();
            assertThat(entry.get("recordLabel").asText())
                    .isEqualTo("Cámara del Aula " + classroom.getRoomNumber() + ", " + building.getName());
            descriptions.add(entry.get("description").asText());
        });
        assertThat(descriptions.get(0)).startsWith("Baja de cámara de aula");
        assertThat(descriptions.get(1)).startsWith("Edición de cámara de aula");
        assertThat(descriptions.get(2)).startsWith("Alta de cámara de aula");
    }

    @Test
    @DisplayName("aula desactivada: la cámara se conserva y se consulta; POST y PUT 409; al reactivar sigue; DELETE funciona")
    void deactivatedClassroom() throws Exception {
        long id = classroom.getId();
        Classroom withoutCamera = data.aula(building);
        perform(mockMvc, postCamera(id, body(URL)), 201);
        mockMvc.perform(delete("/v1/classrooms/{id}/activation", id)).andExpect(status().isOk());
        mockMvc.perform(delete("/v1/classrooms/{id}/activation", withoutCamera.getId())).andExpect(status().isOk());
        clearInvocations(cameraCountService);

        mockMvc.perform(get(CAMERA, id)).andExpect(status().isOk())
                .andExpect(jsonPath("$.unavailableReason").isNotEmpty());
        perform(mockMvc, putCamera(id, body(OTHER_URL)), 409);
        perform(mockMvc, postCamera(withoutCamera.getId(), body(URL)), 409);
        verify(cameraCountService, never()).probe(anyString());

        mockMvc.perform(put("/v1/classrooms/{id}/activation", id)).andExpect(status().isNoContent());
        perform(mockMvc, get(CAMERA, id), 200);
        assertThat(decrypted(id)).isEqualTo(URL);

        mockMvc.perform(delete("/v1/classrooms/{id}/activation", id)).andExpect(status().isOk());
        perform(mockMvc, deleteCamera(id), 204);
        assertThat(rows(id)).isZero();
    }

    @Test
    @DisplayName("aula eliminada (baja lógica): la cámara queda, no se edita y se puede eliminar")
    void deletedClassroom() throws Exception {
        long id = classroom.getId();
        perform(mockMvc, postCamera(id, body(URL)), 201);
        mockMvc.perform(delete("/v1/classrooms/{id}", id)).andExpect(status().isNoContent());

        assertThat(rows(id)).isOne();
        perform(mockMvc, putCamera(id, body(OTHER_URL)), 409);
        perform(mockMvc, deleteCamera(id), 204);
        assertThat(rows(id)).isZero();
    }

    @Test
    @DisplayName("ni las altas ni sus fallas escriben usuario o clave en el log")
    void credentialsNeverReachTheLog(CapturedOutput output) throws Exception {
        long id = classroom.getId();
        perform(mockMvc, postCamera(id, body("rtsp://" + USER + ":" + PASSWORD + "@172.16.1.10")), 400);
        perform(mockMvc, postCamera(id, "{\"rtspUrl\":\"" + URL + "\",\"allowUnverified\":\"quizas\"}"), 400);
        when(cameraCountService.probe(anyString()))
                .thenReturn(new CameraProbeResponseDto(false, null, null, CameraProbeFailure.TIMEOUT, 1L));
        perform(mockMvc, postCamera(id, body(URL)), 422);
        when(cameraCountService.probe(anyString())).thenThrow(new CameraCountUnavailableException("caído"));
        perform(mockMvc, postCamera(id, body(URL)), 503);
        perform(mockMvc, postCamera(id, unverifiedBody(URL)), 201);
        cameraConnects();
        perform(mockMvc, postCamera(id, body(URL)), 409);
        perform(mockMvc, putCamera(id, body(OTHER_URL)), 200);
        cameraCounts();
        perform(mockMvc, postCount(id), 200);
        doThrow(new InvalidCameraUrlException("rechazada"))
                .when(cameraCountService).count(anyString(), anyInt(), anyString());
        perform(mockMvc, postCount(id), 422);

        assertThat(output.getAll()).contains("La cámara no conecta").doesNotContain(USER, PASSWORD);
    }

    @Test
    @DisplayName("conteo manual: 200 con enmascarada y conteo, el servicio recibe la URL en claro y no se guarda nada")
    void manualCount() throws Exception {
        long id = classroom.getId();
        perform(mockMvc, postCamera(id, body(URL)), 201);
        cameraCounts();
        int before = measurements();

        JsonNode response = objectMapper.readTree(perform(mockMvc, postCount(id), 200));

        assertThat(response.get("classroomId").asLong()).isEqualTo(id);
        assertThat(response.get("maskedUrl").asText()).isEqualTo(MASKED);
        assertThat(response.get("count").get("people").asInt()).isEqualTo(12);
        verify(cameraCountService).count(eq(URL), anyInt(), eq("manual-" + id));
        assertThat(measurements()).isEqualTo(before);
    }

    @Test
    @DisplayName("conteo manual: 503 con Retry-After, 422 y 502 según el error del servicio")
    void manualCountErrors() throws Exception {
        long id = classroom.getId();
        perform(mockMvc, postCamera(id, body(URL)), 201);

        doThrow(CameraCountUnavailableException.retryAfter("ocupado", "10"))
                .when(cameraCountService).count(anyString(), anyInt(), anyString());
        mockMvc.perform(postCount(id)).andExpect(status().isServiceUnavailable())
                .andExpect(header().string("Retry-After", "10"));

        doThrow(new InvalidCameraUrlException("rechazada"))
                .when(cameraCountService).count(anyString(), anyInt(), anyString());
        perform(mockMvc, postCount(id), 422);

        doThrow(new CameraCountUnauthorizedException("token"))
                .when(cameraCountService).count(anyString(), anyInt(), anyString());
        perform(mockMvc, postCount(id), 502);
    }

    @Test
    @DisplayName("conteo manual sin cámara: 404 y el servicio no se llama")
    void manualCountWithoutCamera() throws Exception {
        perform(mockMvc, postCount(classroom.getId()), 404);

        verify(cameraCountService, never()).count(anyString(), anyInt(), anyString());
    }

    @Test
    @DisplayName("conteo manual con la URL guardada ilegible: 409 CAMERA_URL_UNREADABLE")
    void manualCountWithUnreadableUrl() throws Exception {
        long id = classroom.getId();
        perform(mockMvc, postCamera(id, body(URL)), 201);
        jdbcTemplate.update("UPDATE aula_camara SET url_cifrada = 'v1:AAAA' WHERE id_aula = ?", id);

        JsonNode problem = objectMapper.readTree(perform(mockMvc, postCount(id), 409));

        assertThat(problem.get("code").asText()).isEqualTo("CAMERA_URL_UNREADABLE");
        verify(cameraCountService, never()).count(anyString(), anyInt(), anyString());
    }

    @Test
    @DisplayName("conteo manual y estado del servicio: auxiliar de otro edificio y CONSULTA 403, sin token 401")
    void countAndHealthAuthorization() throws Exception {
        long id = classroom.getId();
        perform(mockMvc, postCamera(id, body(URL)), 201);
        clearInvocations(cameraCountService);
        MockMvc otherAuxiliar = buildingAdminOf(data.edificio());
        MockMvc consulta = mockMvcAsScoped("consulta-conteo-" + building.getId() + "@frc.utn.edu.ar",
                SystemRole.CONSULTA, ScopeType.BUILDING, building.getId());
        MockMvc anonymous = MockMvcBuilders.webAppContextSetup(webContext).apply(springSecurity()).build();

        perform(otherAuxiliar, postCount(id), 403);
        perform(consulta, postCount(id), 403);
        perform(anonymous, postCount(id), 401);
        perform(consulta, get(HEALTH), 403);
        perform(anonymous, get(HEALTH), 401);
        verifyNoInteractions(cameraCountService);
    }

    @Test
    @DisplayName("estado del servicio: 200 con ready, estimator y version")
    void serviceHealth() throws Exception {
        when(cameraCountService.health()).thenReturn(new CameraCountHealthResponseDto(true, "yolo", "1.2.3", "m"));

        mockMvc.perform(get(HEALTH)).andExpect(status().isOk())
                .andExpect(jsonPath("$.ready").value(true))
                .andExpect(jsonPath("$.estimator").value("yolo"))
                .andExpect(jsonPath("$.version").value("1.2.3"));
    }
}
