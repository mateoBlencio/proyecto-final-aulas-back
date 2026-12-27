package ar.edu.utn.frc.siga.roomrequest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ar.edu.utn.frc.siga.AbstractIntegrationTest;
import ar.edu.utn.frc.siga.common.security.ScopeType;
import ar.edu.utn.frc.siga.auth.model.SystemRole;
import ar.edu.utn.frc.siga.roomrequest.model.RoomRequest;
import ar.edu.utn.frc.siga.roomrequest.model.RoomRequestItem;
import ar.edu.utn.frc.siga.roomrequest.model.RoomRequestStatus;
import ar.edu.utn.frc.siga.roomrequest.model.RoomRequestType;
import ar.edu.utn.frc.siga.roomrequest.repository.RoomRequestRepository;
import ar.edu.utn.frc.siga.roomrequest.service.RoomRequestExpiryService;
import ar.edu.utn.frc.siga.space.model.Building;
import ar.edu.utn.frc.siga.testsupport.IntegrationTestData;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.stream.StreamSupport;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

@Import(IntegrationTestData.class)
@DisplayName("Detalle del pedido: decisiones con autor y plazo estimado (integración)")
class RoomRequestItemDecisionsIntegrationTest extends AbstractIntegrationTest {

    private static final String ITEMS = "/v1/room-requests/items/";

    @Autowired
    private IntegrationTestData testData;
    @Autowired
    private RoomRequestRepository roomRequestRepository;
    @Autowired
    private RoomRequestExpiryService expiryService;
    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private ObjectMapper json;

    @Test
    @DisplayName("SOL-RN-10: cada decisión trae su autor completo, su fecha y su motivo, aunque otra posterior la haya pisado")
    void everyDecisionKeepsItsAuthor() throws Exception {
        String admin = "decide-" + IntegrationTestData.nextSeq() + "@frc.utn.edu.ar";
        String auxiliary = "deriva-" + IntegrationTestData.nextSeq() + "@frc.utn.edu.ar";
        Building building = testData.edificio();
        Long classroomId = testData.aula(building).getId();
        MockMvc asAdmin = mockMvcAs(admin, SystemRole.ADMINISTRADOR);
        MockMvc asAuxiliary = mockMvcAsScoped(auxiliary, SystemRole.AUXILIAR_AULICO, ScopeType.BUILDING, building.getId());
        jdbc.update("UPDATE usuario SET avatar_estilo = 'SHAPES', avatar_semilla = 'abc' WHERE correo = ?", auxiliary);
        Long id = seedNew(LocalDate.now().plusDays(20));

        assertThat(decisions(asAdmin, id)).isEmpty();
        act(asAdmin, id, "derive", "{\"buildingId\":" + building.getId() + "}");
        act(asAuxiliary, id, "return", "{\"reason\":\"No hay lugar\"}");
        act(asAdmin, id, "derive", "{\"buildingId\":" + building.getId() + "}");
        act(asAuxiliary, id, "assign", "{\"classroomIds\":[" + classroomId + "],\"reason\":\"Entra justo\"}");
        act(asAuxiliary, id, "notify", "{}");
        act(asAdmin, id, "take-over", "{\"reason\":\"Lo sigue Subsecretaría\"}");
        act(asAdmin, id, "reopen", "{\"reason\":\"Pide otra aula\"}");
        act(asAdmin, id, "cancel", "{\"reason\":\"Se suspendió\"}");

        List<JsonNode> decisions = decisions(asAdmin, id);
        assertThat(decisions).extracting(d -> d.get("kind").asText()).containsExactly("DERIVED", "RETURNED",
                "DERIVED", "ASSIGNED", "NOTIFIED", "TAKEN_OVER", "REOPENED", "CANCELLED");
        assertThat(decisions).extracting(d -> d.get("reason").isNull() ? null : d.get("reason").asText()).containsExactly(null, "No hay lugar",
                null, "Entra justo", null, "Lo sigue Subsecretaría", "Pide otra aula", "Se suspendió");
        assertThat(decisions).extracting(d -> d.get("author").get("id").asLong()).containsExactly(userId(admin),
                userId(auxiliary), userId(admin), userId(auxiliary), userId(auxiliary), userId(admin), userId(admin),
                userId(admin));
        assertThat(decisions).allSatisfy(d -> {
            assertThat(d.get("author").get("fullName").asText()).isNotBlank();
            assertThat(d.get("automatic").asBoolean()).isFalse();
            assertThat(Instant.parse(d.get("date").asText())).isCloseTo(Instant.now(), within(5, ChronoUnit.MINUTES));
        });
        assertThat(decisions.get(1).get("author").get("avatar").get("seed").asText()).isEqualTo("abc");
        assertThat(decisions.get(1).get("author").get("photoVersion").isNull()).isTrue();
        assertThat(decisions.get(0).get("author").get("avatar").isNull()).isTrue();
    }

    @Test
    @DisplayName("SOL-RN-09: la confirmación por plazo sale como automática y sin autor")
    void automaticAcceptanceHasNoAuthor() throws Exception {
        Long id = seedNew(LocalDate.now().plusDays(20));
        act(mockMvc, id, "assign", "{\"classroomIds\":[" + testData.aula(testData.edificio()).getId() + "]}");
        act(mockMvc, id, "notify", "{}");
        jdbc.update("UPDATE solicitud_aula_item SET plazo_aceptacion = now() - interval '1 hour' WHERE id_item = ?", id);

        expiryService.acceptOverdueNotifiedItems();

        JsonNode last = decisions(mockMvc, id).getLast();
        assertThat(last.get("kind").asText()).isEqualTo("ACCEPTED");
        assertThat(last.get("automatic").asBoolean()).isTrue();
        assertThat(last.get("author").isNull()).isTrue();
    }

    @Test
    @DisplayName("SOL-RN-10: el autor sin usuario queda nulo y una aceptación a mano lleva a quien la confirmó")
    void unknownAuthorIsNull() throws Exception {
        String gone = "se-fue-" + IntegrationTestData.nextSeq() + "@frc.utn.edu.ar";
        Long id = seedNew(LocalDate.now().plusDays(20));
        act(mockMvc, id, "assign", "{\"classroomIds\":[" + testData.aula(testData.edificio()).getId() + "]}");
        act(mockMvc, id, "notify", "{}");
        act(mockMvc, id, "confirm", "{}");
        jdbc.update("UPDATE solicitud_aula_item_aud SET decidido_por = ? WHERE id_item = ? AND estado = 'NOTIFIED'", gone, id);

        List<JsonNode> decisions = decisions(mockMvc, id);
        assertThat(decisions.get(1).get("author").isNull()).isTrue();
        assertThat(decisions.get(1).get("automatic").asBoolean()).isFalse();
        assertThat(decisions.getLast().get("kind").asText()).isEqualTo("ACCEPTED");
        assertThat(decisions.getLast().get("author").get("fullName").asText()).isEqualTo("Fixture User");
    }

    @Test
    @DisplayName("SOL-RN-09: el plazo estimado coincide con el que fija la notificación y deja de venir después")
    void estimatedDeadlineMatchesNotify() throws Exception {
        for (int days : new int[] {2, 40}) {
            Long id = seedNew(LocalDate.now().plusDays(days));
            JsonNode before = detail(mockMvc, id);
            assertThat(before.get("referenceDate").asText()).isEqualTo(LocalDate.now().plusDays(days).toString());
            Instant estimated = Instant.parse(before.get("estimatedAcceptanceDeadline").asText());

            act(mockMvc, id, "assign", "{\"classroomIds\":[" + testData.aula(testData.edificio()).getId() + "]}");
            act(mockMvc, id, "notify", "{}");

            JsonNode after = detail(mockMvc, id);
            assertThat(Instant.parse(after.get("item").get("acceptanceDeadline").asText()))
                    .isCloseTo(estimated, within(1, ChronoUnit.MINUTES));
            assertThat(after.get("estimatedAcceptanceDeadline").isNull()).isTrue();
        }
    }

    @Test
    @DisplayName("SOL-RN-09: un pedido cuya fecha ya pasó no tiene plazo estimado")
    void occurredHasNoEstimate() throws Exception {
        assertThat(detail(mockMvc, seedNew(LocalDate.now().minusDays(2))).get("estimatedAcceptanceDeadline").isNull()).isTrue();
    }

    @Test
    @DisplayName("SOL-RN-07: el auxiliar que no puede ver el pedido no recibe las decisiones ni el plazo")
    void outsiderGetsNothing() throws Exception {
        Building building = testData.edificio();
        mockMvcAsScoped("propio-" + IntegrationTestData.nextSeq() + "@frc.utn.edu.ar", SystemRole.AUXILIAR_AULICO,
                ScopeType.BUILDING, building.getId());
        Long id = seedNew(LocalDate.now().plusDays(20));
        act(mockMvc, id, "derive", "{\"buildingId\":" + building.getId() + "}");

        String body = mockMvcAsScoped("ajeno-" + IntegrationTestData.nextSeq() + "@frc.utn.edu.ar",
                SystemRole.AUXILIAR_AULICO, ScopeType.BUILDING, testData.edificio().getId())
                .perform(get(ITEMS + id)).andExpect(status().is4xxClientError())
                .andReturn().getResponse().getContentAsString();

        assertThat(body).doesNotContain("decisions", "estimatedAcceptanceDeadline", "Fixture User");
    }

    private Long seedNew(LocalDate date) {
        IntegrationTestData.SubjectAndCommission academic = testData.materiaYComision();
        RoomRequest request = testData.solicitudDeAula(RoomRequestType.PARTIAL_EXAM_OFF_SCHEDULE, academic.subjectId());
        RoomRequestItem item = testData.itemDePedido(request, academic.commissionId(), date, RoomRequestStatus.NEW);
        roomRequestRepository.save(request);
        return item.getId();
    }

    private void act(MockMvc mvc, Long id, String action, String body) throws Exception {
        mvc.perform(post(ITEMS + id + "/" + action).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk());
    }

    private JsonNode detail(MockMvc mvc, Long id) throws Exception {
        return json.readTree(mvc.perform(get(ITEMS + id)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsByteArray());
    }

    private List<JsonNode> decisions(MockMvc mvc, Long id) throws Exception {
        return StreamSupport.stream(detail(mvc, id).get("decisions").spliterator(), false).toList();
    }

    private Long userId(String email) {
        return jdbc.queryForObject("SELECT id_usuario FROM usuario WHERE correo = ?", Long.class, email);
    }
}
