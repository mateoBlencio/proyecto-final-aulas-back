package ar.edu.utn.frc.siga.roomrequest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasKey;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ar.edu.utn.frc.siga.AbstractIntegrationTest;
import ar.edu.utn.frc.siga.auth.model.SystemRole;
import ar.edu.utn.frc.siga.common.security.ScopeType;
import ar.edu.utn.frc.siga.roomrequest.model.RoomRequest;
import ar.edu.utn.frc.siga.roomrequest.model.RoomRequestItem;
import ar.edu.utn.frc.siga.roomrequest.model.RoomRequestStatus;
import ar.edu.utn.frc.siga.roomrequest.model.RoomRequestType;
import ar.edu.utn.frc.siga.roomrequest.repository.RoomRequestRepository;
import ar.edu.utn.frc.siga.space.model.Building;
import ar.edu.utn.frc.siga.testsupport.IntegrationTestData;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@Import(IntegrationTestData.class)
@DisplayName("Bandeja de pedidos: pestañas, grupos y vistos (integración)")
class RoomRequestTrayIntegrationTest extends AbstractIntegrationTest {

    private static final String ITEMS = "/v1/room-requests/items";
    private static final List<String> TABS = List.of("TO_RESOLVE", "DERIVED", "NOTIFIED", "RESOLVED", "CLOSED");
    private static final LocalDate TODAY = LocalDate.now();

    @Autowired
    private IntegrationTestData testData;
    @Autowired
    private RoomRequestRepository repository;
    @Autowired
    private ObjectMapper objectMapper;
    @Autowired
    private JdbcTemplate jdbc;

    private IntegrationTestData.SubjectAndCommission academic;
    private RoomRequest request;

    @BeforeEach
    void setUp() {
        academic = testData.materiaYComision();
        request = testData.solicitudDeAula(RoomRequestType.PARTIAL_EXAM_OFF_SCHEDULE, academic.subjectId());
    }

    @Test
    @DisplayName("SOL-RN-11: cada pedido está en una sola pestaña y la suma de las pestañas es el total")
    void eachItemIsInExactlyOneTab() throws Exception {
        for (RoomRequestStatus status : RoomRequestStatus.values()) {
            item(TODAY.plusDays(20), status);
            item(TODAY.minusDays(20), status);
        }
        repository.save(request);

        List<Long> inTabs = new ArrayList<>();
        for (String tab : TABS) {
            inTabs.addAll(ids(mockMvc, "tab", tab));
        }
        assertThat(inTabs).doesNotHaveDuplicates().hasSize(12)
                .containsExactlyInAnyOrderElementsOf(ids(mockMvc));
        assertThat(tabCounts(mockMvc)).containsExactly("TO_RESOLVE 4", "DERIVED 2", "NOTIFIED 2", "RESOLVED 1", "CLOSED 3");
    }

    @Test
    @DisplayName("SOL-RN-11: el auxiliar tiene lo derivado en Por resolver y no tiene la pestaña Derivados")
    void auxiliaryTabs() throws Exception {
        Building building = testData.edificio();
        RoomRequestItem derived = item(TODAY.plusDays(20), RoomRequestStatus.NEW);
        derived.deriveTo(building.getId(), "sub@frc.utn.edu.ar", Instant.now());
        item(TODAY.plusDays(21), RoomRequestStatus.NEW);
        repository.save(request);
        MockMvc auxiliary = auxiliaryOf(building);

        assertThat(ids(auxiliary, "tab", "TO_RESOLVE")).containsExactly(derived.getId());
        assertThat(ids(auxiliary, "tab", "DERIVED")).isEmpty();
        assertThat(tabCounts(auxiliary)).containsExactly("TO_RESOLVE 1", "NOTIFIED 0", "RESOLVED 0", "CLOSED 0");
        assertThat(ids(mockMvc, "tab", "DERIVED")).containsExactly(derived.getId());
    }

    @Test
    @DisplayName("SOL-RN-10: distingue lo que canceló una persona de lo que venció, con su día de cierre")
    void closureReasons() throws Exception {
        RoomRequestItem cancelled = item(TODAY.plusDays(20), RoomRequestStatus.CANCELLED);
        RoomRequestItem expired = item(TODAY.minusDays(3), RoomRequestStatus.NEW);
        expired.decide(RoomRequestStatus.CANCELLED, "SISTEMA", "Vencido", Instant.now());
        RoomRequestItem done = item(TODAY.minusDays(40), RoomRequestStatus.RESOLVED);
        repository.save(request);

        assertThat(ids(mockMvc, "closureReason", "EXPIRED")).containsExactly(expired.getId());
        assertThat(ids(mockMvc, "closureReason", "CANCELLED")).containsExactly(cancelled.getId());
        JsonNode closed = list(mockMvc, "tab", "CLOSED", "sort", "closedOn,desc");
        assertThat(closed.get(2).get("itemId").asLong()).isEqualTo(done.getId());
        assertThat(closed.get(2).get("closedOn").asText()).isEqualTo(TODAY.minusDays(40).toString());
        assertThat(closed.get(0).get("closedOn").asText()).isEqualTo(TODAY.toString());
        JsonNode groups = summary(mockMvc, "CLOSED").get("groups");
        assertThat(groups).hasSize(2);
        assertThat(groups.get(0).get("key").asText()).isEqualTo(YearMonth.from(TODAY).toString());
        assertThat(groups.get(0).get("count").asInt()).isEqualTo(2);
    }

    @Test
    @DisplayName("un cambio regular ocurrió recién con la última clase de la cursada, y su fecha es la próxima")
    void regularChangeUsesTheCourse() throws Exception {
        LocalDate next = TODAY.plusDays(2);
        Long running = testData.eventoRecurrente(academic.subjectId(), academic.commissionId(), next.getDayOfWeek(),
                LocalTime.of(8, 0), 60, next, next.plusWeeks(2), 20);
        Long finished = testData.eventoRecurrente(academic.subjectId(), academic.commissionId(), next.getDayOfWeek(),
                LocalTime.of(10, 0), 60, next.minusWeeks(1), next.minusWeeks(1), 20);
        RoomRequest regular = testData.solicitudDeAula(RoomRequestType.REGULAR_ROOM_CHANGE, academic.subjectId());
        RoomRequestItem open = regularItem(regular, running, next);
        RoomRequestItem over = regularItem(regular, finished, next);
        repository.save(regular);

        JsonNode resolved = list(mockMvc, "tab", "RESOLVED");
        assertThat(resolved).hasSize(1);
        assertThat(resolved.get(0).get("itemId").asLong()).isEqualTo(open.getId());
        assertThat(resolved.get(0).get("referenceDate").asText()).isEqualTo(next.toString());
        JsonNode closed = list(mockMvc, "tab", "CLOSED");
        assertThat(closed.get(0).get("itemId").asLong()).isEqualTo(over.getId());
        assertThat(closed.get(0).get("closedOn").asText()).isEqualTo(next.minusWeeks(1).toString());
        assertThat(ids(mockMvc, "occurrence", "UPCOMING")).containsExactly(open.getId());
        assertThat(ids(mockMvc, "occurrence", "PAST")).containsExactly(over.getId());
    }

    @Test
    @DisplayName("busca en docente o materia sin distinguir tildes ni mayúsculas, y los grupos suman la pestaña")
    void searchAndDueGroups() throws Exception {
        item(TODAY.plusDays(1), RoomRequestStatus.NEW);
        item(TODAY.plusDays(10), RoomRequestStatus.NEW);
        item(TODAY.plusDays(30), RoomRequestStatus.IN_EVALUATION);
        repository.save(request);
        String subject = jdbc.queryForObject("SELECT nombre FROM materia WHERE id_materia = ?", String.class, academic.subjectId());

        assertThat(ids(mockMvc, "q", "LÓVELACE")).hasSize(3);
        assertThat(ids(mockMvc, "q", subject.toUpperCase())).hasSize(3);
        assertThat(ids(mockMvc, "q", "lovelace " + subject)).hasSize(3);
        String course = jdbc.queryForObject("SELECT codigo_curso FROM comision WHERE id_comision = ?", String.class, academic.commissionId());
        assertThat(ids(mockMvc, "q", course.toLowerCase() + " lovelace")).hasSize(3);
        assertThat(ids(mockMvc, "q", "lovelace inexistente")).isEmpty();
        assertThat(ids(mockMvc, "q", "100%")).isEmpty();
        JsonNode groups = summary(mockMvc, "TO_RESOLVE").get("groups");
        assertThat(groups.valueStream().map(g -> g.get("key").asText() + " " + g.get("count").asInt()))
                .containsExactly("WITHIN_ALERT_DAYS 1", "NEXT_TWO_WEEKS 1", "LATER 1");
    }

    @Test
    @DisplayName("ordena por lo que muestran las columnas, sin distinguir tildes ni mayúsculas y con los vacíos al final")
    void sortsByVisibleColumns() throws Exception {
        String tag = "Orden" + IntegrationTestData.nextSeq();
        long first = sortable(RoomRequestType.CONFERENCE, "zoe " + tag, null, null);
        long second = sortable(RoomRequestType.PARTIAL_EXAM_IN_CLASS, "Álvaro " + tag, "álgebra", "2K1");
        long third = sortable(RoomRequestType.ONE_TIME_ROOM_CHANGE, "Bruno " + tag, "Zoología", "1K9");
        long fourth = sortable(RoomRequestType.FINAL_EXAM, "ángela " + tag, "Física", "10K1");

        assertSorted(tag, "type", List.of(third, first, fourth, second), List.of(second, fourth, first, third));
        assertSorted(tag, "teacher", List.of(second, fourth, third, first), List.of(first, third, fourth, second));
        assertSorted(tag, "subject", List.of(second, fourth, third, first), List.of(third, fourth, second, first));
        assertSorted(tag, "commission", List.of(fourth, third, second, first), List.of(second, third, fourth, first));
    }

    @Test
    @DisplayName("SOL-RN-10: ordenar por estado sigue el texto visible, con lo vencido aparte de lo cancelado")
    void sortsByVisibleStatus() throws Exception {
        RoomRequestItem fresh = item(TODAY.plusDays(20), RoomRequestStatus.NEW);
        RoomRequestItem evaluating = item(TODAY.plusDays(20), RoomRequestStatus.IN_EVALUATION);
        RoomRequestItem expired = item(TODAY.minusDays(3), RoomRequestStatus.NEW);
        expired.decide(RoomRequestStatus.CANCELLED, "SISTEMA", "Vencido", Instant.now());
        RoomRequestItem cancelled = item(TODAY.plusDays(20), RoomRequestStatus.CANCELLED);
        RoomRequestItem resolved = item(TODAY.plusDays(20), RoomRequestStatus.RESOLVED);
        repository.save(request);

        assertThat(ids(mockMvc, "sort", "status,asc")).containsExactly(cancelled.getId(), evaluating.getId(),
                fresh.getId(), resolved.getId(), expired.getId());
        assertThat(ids(mockMvc, "sort", "status,desc")).containsExactly(expired.getId(), resolved.getId(),
                fresh.getId(), evaluating.getId(), cancelled.getId());
    }

    @Test
    @DisplayName("un parcial fuera de horario sin comisión propia se ordena por la primera que muestra")
    void sortsByActiveCommissionWhenTheItemHasNone() throws Exception {
        LocalDate day = TODAY.plusDays(20);
        testData.eventoRecurrente(academic.subjectId(), academic.commissionId(), day.getDayOfWeek(),
                LocalTime.of(8, 0), 60, day.minusWeeks(1), day.plusWeeks(2), 20);
        RoomRequestItem withoutAny = testData.itemDePedido(request, null, null, RoomRequestStatus.NEW);
        RoomRequestItem shown = testData.itemDePedido(request, null, day, RoomRequestStatus.NEW);
        repository.save(request);

        assertThat(ids(mockMvc, "sort", "commission,asc")).containsExactly(shown.getId(), withoutAny.getId());
        assertThat(ids(mockMvc, "sort", "commission,desc")).containsExactly(shown.getId(), withoutAny.getId());
    }

    private void assertSorted(String tag, String field, List<Long> ascending, List<Long> descending) throws Exception {
        assertThat(sorted(tag, field + ",asc")).as(field + " asc").containsExactlyElementsOf(ascending);
        assertThat(sorted(tag, field + ",desc")).as(field + " desc").containsExactlyElementsOf(descending);
    }

    private List<Long> sorted(String tag, String sort) throws Exception {
        return objectMapper.readTree(mockMvc.perform(get(ITEMS).param("q", tag).param("sort", sort))
                        .andExpect(status().isOk()).andReturn().getResponse().getContentAsString())
                .get("content").valueStream().map(row -> row.get("itemId").asLong()).toList();
    }

    private long sortable(RoomRequestType type, String teacher, String subject, String course) {
        IntegrationTestData.SubjectAndCommission own = subject == null ? null : testData.materiaYComision();
        if (own != null) {
            jdbc.update("UPDATE materia SET nombre = ? WHERE id_materia = ?", subject, own.subjectId());
            jdbc.update("UPDATE comision SET codigo_curso = ? WHERE id_comision = ?", course, own.commissionId());
        }
        RoomRequest saved = testData.solicitudDeAula(type, own == null ? null : own.subjectId());
        RoomRequestItem item = testData.itemDePedido(saved, own == null ? null : own.commissionId(),
                TODAY.plusDays(20), RoomRequestStatus.NEW);
        repository.saveAndFlush(saved);
        jdbc.update("UPDATE solicitud_aula SET docente_nombre = ? WHERE id_solicitud = ?", teacher, saved.getId());
        return item.getId();
    }

    @Test
    @DisplayName("tab con statuses, un sort desconocido y una búsqueda larga dan 400")
    void invalidParameters() throws Exception {
        mockMvc.perform(get(ITEMS).param("tab", "CLOSED").param("statuses", "NEW")).andExpect(status().isBadRequest());
        mockMvc.perform(get(ITEMS).param("q", "x".repeat(101))).andExpect(status().isBadRequest());
        mockMvc.perform(get(ITEMS).param("sort", "materia,asc")).andExpect(status().isBadRequest());
        mockMvc.perform(get(ITEMS + "/summary")).andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("SOL-RN-12: el detalle no marca; marcar por id quita el punto solo a ese usuario")
    void markingByIdIsPerUser() throws Exception {
        RoomRequestItem item = item(TODAY.plusDays(20), RoomRequestStatus.NEW);
        RoomRequestItem other = item(TODAY.plusDays(21), RoomRequestStatus.NEW);
        repository.save(request);

        mockMvc.perform(get(ITEMS + "/" + item.getId())).andExpect(status().isOk())
                .andExpect(jsonPath("$.seen").value(false)).andExpect(jsonPath("$", hasKey("closureReason")));
        assertThat(ids(mockMvc, "seen", "false")).containsExactly(item.getId(), other.getId());

        seen(mockMvc, "{\"ids\":[" + item.getId() + ",999999999]}", 204);
        assertThat(ids(mockMvc, "seen", "false")).containsExactly(other.getId());
        assertThat(ids(consultant(), "seen", "true")).as("un usuario nuevo ve como vistos los anteriores a su alta").hasSize(2);
        RoomRequest later = testData.solicitudDeAula(RoomRequestType.CONFERENCE, academic.subjectId());
        RoomRequestItem newest = testData.itemDePedido(later, null, TODAY.plusDays(22), RoomRequestStatus.NEW);
        repository.save(later);
        assertThat(ids(consultant(), "seen", "false")).containsExactly(newest.getId());
    }

    @Test
    @DisplayName("SOL-RN-12: para el auxiliar vuelve a estar sin ver si se lo derivan de nuevo, y no puede marcar lo ajeno")
    void derivingAgainMakesItUnseen() throws Exception {
        Building building = testData.edificio();
        MockMvc auxiliary = auxiliaryOf(building);
        RoomRequestItem item = item(TODAY.plusDays(20), RoomRequestStatus.NEW);
        RoomRequestItem foreign = item(TODAY.plusDays(21), RoomRequestStatus.NEW);
        item.deriveTo(building.getId(), "sub@frc.utn.edu.ar", Instant.now());
        repository.save(request);

        seen(auxiliary, "{\"tab\":\"TO_RESOLVE\"}", 204);
        seen(auxiliary, "{\"ids\":[" + foreign.getId() + "]}", 204);
        assertThat(ids(auxiliary, "seen", "false")).isEmpty();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM solicitud_item_visto WHERE id_item = ?", Integer.class,
                foreign.getId())).isZero();

        jdbc.update("UPDATE solicitud_aula_item SET fecha_derivacion = now() + interval '1 second' WHERE id_item = ?", item.getId());
        assertThat(ids(auxiliary, "seen", "false")).containsExactly(item.getId());
    }

    @Test
    @DisplayName("marcar exige ids o tab, nunca ambos ni ninguno")
    void markingNeedsIdsOrTab() throws Exception {
        seen(mockMvc, "{}", 400);
        seen(mockMvc, "{\"ids\":[1],\"tab\":\"CLOSED\"}", 400);
        seen(mockMvc, "{\"ids\":[]}", 400);
    }

    private RoomRequestItem item(LocalDate date, RoomRequestStatus status) {
        return testData.itemDePedido(request, academic.commissionId(), date, status);
    }

    private static RoomRequestItem regularItem(RoomRequest regular, Long eventId, LocalDate day) {
        RoomRequestItem item = RoomRequestItem.builder().sourceRecurringEventId(eventId).dayOfWeek(day.getDayOfWeek())
                .classroomCount(1).build();
        regular.addItem(item);
        item.decide(RoomRequestStatus.RESOLVED, "sub@frc.utn.edu.ar", null, Instant.now());
        return item;
    }

    private MockMvc auxiliaryOf(Building building) {
        return mockMvcAsScoped("aux-bandeja-" + building.getId() + "@frc.utn.edu.ar", SystemRole.AUXILIAR_AULICO,
                ScopeType.BUILDING, building.getId());
    }

    private MockMvc consultant() {
        return mockMvcAs("consulta-bandeja-" + academic.subjectId() + "@frc.utn.edu.ar", SystemRole.CONSULTA);
    }

    private void seen(MockMvc mvc, String body, int expected) throws Exception {
        mvc.perform(post(ITEMS + "/seen").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().is(expected));
    }

    private JsonNode list(MockMvc mvc, String... params) throws Exception {
        return read(mvc, get(ITEMS).param("size", "50"), params).get("content");
    }

    private List<Long> ids(MockMvc mvc, String... params) throws Exception {
        return list(mvc, params).valueStream().map(row -> row.get("itemId").asLong()).toList();
    }

    private JsonNode summary(MockMvc mvc, String tab) throws Exception {
        return read(mvc, get(ITEMS + "/summary"), "tab", tab);
    }

    private List<String> tabCounts(MockMvc mvc) throws Exception {
        return summary(mvc, "TO_RESOLVE").get("tabs").valueStream()
                .map(t -> t.get("tab").asText() + " " + t.get("count").asInt()).toList();
    }

    private JsonNode read(MockMvc mvc, MockHttpServletRequestBuilder builder, String... params) throws Exception {
        builder.param("subjectId", academic.subjectId().toString());
        for (int i = 0; i < params.length; i += 2) {
            builder.param(params[i], params[i + 1]);
        }
        return objectMapper.readTree(mvc.perform(builder).andExpect(status().isOk()).andReturn().getResponse()
                .getContentAsString());
    }
}
