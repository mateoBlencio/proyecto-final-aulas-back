package ar.edu.utn.frc.siga.audit;

import static ar.edu.utn.frc.siga.testsupport.TestImages.twoColors;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.mockingDetails;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ar.edu.utn.frc.siga.AbstractIntegrationTest;
import ar.edu.utn.frc.siga.audit.repository.AuditRecordStateRepository;
import ar.edu.utn.frc.siga.auth.model.SystemRole;
import ar.edu.utn.frc.siga.auth.repository.UserRepository;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@DisplayName("Listado de auditoría: actor y detalle de un solo registro (integración)")
class AuditListingDetailIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private ObjectMapper objectMapper;
    @Autowired
    private JdbcTemplate jdbcTemplate;
    @Autowired
    private PlatformTransactionManager transactionManager;
    @Autowired
    private UserRepository userRepository;
    @MockitoSpyBean
    private AuditRecordStateRepository stateRepository;

    private static String uniqueEmail() {
        return "listado" + System.nanoTime() + "@frc.utn.edu.ar";
    }

    private long createUser(String email, boolean withRole) throws Exception {
        String role = withRole ? ",\"initialRole\":{\"role\":\"CONSULTA\",\"scopeType\":\"GLOBAL\"}" : "";
        String body = mockMvc.perform(post("/v1/users").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + email + "\",\"password\":\"clave-segura-2026\","
                                + "\"firstName\":\"Lista\",\"lastName\":\"Do\"" + role + "}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(body).get("id").asLong();
    }

    private JsonNode listing(String... params) throws Exception {
        var request = get("/v1/audit");
        for (int i = 0; i < params.length; i += 2) {
            request.param(params[i], params[i + 1]);
        }
        return objectMapper.readTree(mockMvc.perform(request).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString()).get("content");
    }

    private JsonNode entryOfRevision(int revision) throws Exception {
        for (JsonNode entry : listing("size", "200")) {
            if (entry.get("revision").asInt() == revision) {
                return entry;
            }
        }
        throw new AssertionError("Sin entrada para la revisión " + revision);
    }

    private int lastRevisionOfUser(long id) {
        return jdbcTemplate.queryForObject("SELECT MAX(rev) FROM usuario_aud WHERE id_usuario = ?", Integer.class, id);
    }

    private static List<String> changedFields(JsonNode entry) {
        List<String> fields = new ArrayList<>();
        entry.get("changes").forEach(change -> fields.add(change.get("field").asString()));
        return fields;
    }

    @Test
    @DisplayName("una operación sobre un solo registro trae recordLabel y changes en el listado")
    void singleRecordOperationCarriesDetail() throws Exception {
        String email = uniqueEmail();
        long id = createUser(email, false);

        JsonNode entry = entryOfRevision(lastRevisionOfUser(id));

        assertThat(entry.get("type").asString()).isEqualTo("OPERATION");
        assertThat(entry.get("recordLabel").asString()).isEqualTo("Lista Do");
        assertThat(changedFields(entry)).contains("email", "firstName", "lastName");
    }

    @Test
    @DisplayName("AUD-RN-02: una entrada cuya fila de auditoría falta sale sin detalle y no rompe el listado")
    void entryWithoutItsAuditRowHasNoDetail() throws Exception {
        long operationUser = createUser(uniqueEmail(), false);
        int operation = lastRevisionOfUser(operationUser);
        long looseUser = createUser(uniqueEmail(), false);
        new TransactionTemplate(transactionManager).executeWithoutResult(tx ->
                userRepository.findById(looseUser).orElseThrow().setFirstName("Cambiado"));
        int loose = lastRevisionOfUser(looseUser);
        jdbcTemplate.update("DELETE FROM usuario_aud WHERE rev IN (?, ?)", operation, loose);

        for (int revision : new int[] {operation, loose}) {
            JsonNode entry = entryOfRevision(revision);
            assertThat(entry.get("recordCount").isNull() ? 1 : entry.get("recordCount").asInt()).isEqualTo(1);
            assertThat(entry.get("recordLabel").isNull()).isTrue();
            assertThat(entry.get("changes").isNull()).isTrue();
        }
        jdbcTemplate.update("DELETE FROM revinfo_resumen WHERE rev IN (?, ?)", operation, loose);
    }

    @Test
    @DisplayName("un cambio suelto trae changes en el listado")
    void looseChangeCarriesDetail() throws Exception {
        long id = createUser(uniqueEmail(), false);
        new TransactionTemplate(transactionManager).executeWithoutResult(tx ->
                userRepository.findById(id).orElseThrow().setFirstName("Cambiado"));

        JsonNode entry = entryOfRevision(lastRevisionOfUser(id));

        assertThat(entry.get("type").asString()).isEqualTo("CHANGE");
        assertThat(changedFields(entry)).containsExactly("firstName");
    }

    @Test
    @DisplayName("una operación sobre varios registros sigue sin recordLabel ni changes")
    void multiRecordOperationHasNoDetail() throws Exception {
        long id = createUser(uniqueEmail(), true);

        JsonNode entry = entryOfRevision(lastRevisionOfUser(id));

        assertThat(entry.get("recordCount").asInt()).isEqualTo(2);
        assertThat(entry.get("recordLabel").isNull()).isTrue();
        assertThat(entry.get("changes").isNull()).isTrue();
    }

    @Test
    @DisplayName("cada entrada trae userId y photoVersion de quien hizo el cambio")
    void entriesCarryActorIdAndPhotoVersion() throws Exception {
        String email = uniqueEmail();
        MockMvc actor = mockMvcAs(email, SystemRole.CONSULTA);
        long id = userRepository.findByEmailAndEnabledTrue(email).orElseThrow().getId();
        String me = actor.perform(multipart(HttpMethod.PUT, "/v1/users/me/photo")
                        .file(new MockMultipartFile("file", "a.png", "image/png", twoColors("png", 300, 300))))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        JsonNode entry = listing("user", email).get(0);

        assertThat(entry.get("userId").asLong()).isEqualTo(id);
        assertThat(entry.get("photoVersion").asLong())
                .isEqualTo(objectMapper.readTree(me).get("photoVersion").asLong());
    }

    @Test
    @DisplayName("el detalle del listado se resuelve por lote: una página más grande no suma consultas de estado")
    void detailIsResolvedInBatch() throws Exception {
        for (int i = 0; i < 6; i++) {
            createUser(uniqueEmail(), false);
        }
        clearInvocations(stateRepository);
        assertThat(listing("entityType", "Usuario", "size", "2")).hasSize(2);
        int forTwo = mockingDetails(stateRepository).getInvocations().size();
        clearInvocations(stateRepository);

        JsonNode page = listing("entityType", "Usuario", "size", "6");

        assertThat(page).hasSize(6).allSatisfy(entry -> assertThat(entry.get("changes").isArray()).isTrue());
        assertThat(mockingDetails(stateRepository).getInvocations()).hasSize(forTwo);
    }
}
