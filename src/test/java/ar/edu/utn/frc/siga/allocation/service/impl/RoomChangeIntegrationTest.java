package ar.edu.utn.frc.siga.allocation.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ar.edu.utn.frc.siga.common.security.ScopeType;
import ar.edu.utn.frc.siga.auth.model.SystemRole;
import ar.edu.utn.frc.siga.events.repository.OccurrenceRepository;
import ar.edu.utn.frc.siga.space.model.Building;
import ar.edu.utn.frc.siga.space.model.Classroom;
import ar.edu.utn.frc.siga.AbstractIntegrationTest;
import ar.edu.utn.frc.siga.testsupport.IntegrationTestData;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.temporal.TemporalAdjusters;
import java.util.List;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

@Import(IntegrationTestData.class)
@DisplayName("Cambios de aula por evento (integración)")
class RoomChangeIntegrationTest extends AbstractIntegrationTest {

    private static final String BOARD = "/v1/allocations/occurrences-board";

    @Autowired
    private IntegrationTestData testData;
    @Autowired
    private OccurrenceRepository occurrenceRepository;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private ObjectMapper objectMapper;
    @Autowired
    private RoomChangeBackfill backfill;

    private IntegrationTestData.SubjectAndCommission course;
    private String specialty;
    private Building building;
    private Classroom first;
    private Classroom second;

    @BeforeEach
    void setUp() {
        course = testData.materiaYComision();
        specialty = jdbc.queryForObject("""
                SELECT es.nombre FROM materia m JOIN plan_estudio p ON p.id_plan = m.id_plan
                JOIN especialidad es ON es.id_especialidad = p.id_especialidad WHERE m.id_materia = ?
                """, String.class, course.subjectId());
        building = testData.edificio();
        first = testData.aula(building, testData.tipoAulaPorDefecto(), 100);
        second = testData.aula(building, testData.tipoAulaPorDefecto(), 100);
    }

    @Test
    @DisplayName("EVT-RN-06: cuenta operaciones y no fechas; la primera asignación no cuenta")
    void countsOperationsNotDates() throws Exception {
        LocalDate from = LocalDate.now().plusDays(30);
        Long moved = event(from, from.plusWeeks(2), 8);
        Long still = event(from, from, 10);
        assign(moved, first);
        assign(still, first);
        assertThat(eventNode(board(), moved).get("roomChangeCount").asInt()).isZero();

        move(mockMvc, moved, second);
        move(mockMvc, moved, first);

        assertThat(eventNode(board(), moved).get("roomChangeCount").asInt()).isEqualTo(2);
        assertThat(eventIds(board("sort", "roomChangeCount,desc"))).containsExactly(moved, still);
        assertThat(eventIds(board("minRoomChanges", "2"))).containsExactly(moved);
        assertThat(eventIds(board("minRoomChanges", "3"))).isEmpty();
        mockMvc.perform(get(BOARD).param("minRoomChanges", "0")).andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("el auxiliar cuenta los cambios que salieron de su edificio o llegaron a él")
    void auxiliaryCountsOnlyOwnBuildings() throws Exception {
        Building other = testData.edificio();
        LocalDate date = LocalDate.now().plusDays(30);
        Long event = event(date, date, 8);
        assign(event, first);
        move(mockMvc, event, second);
        move(mockMvc, event, testData.aula(other, testData.tipoAulaPorDefecto(), 100));

        assertThat(eventNode(board(auxiliaryOf(other)), event).get("roomChangeCount").asInt()).isEqualTo(1);
        assertThat(eventNode(board(), event).get("roomChangeCount").asInt()).isEqualTo(2);
    }

    @Test
    @DisplayName("guarda el rol que tiene el autor al hacer el cambio")
    void storesAuthorRole() throws Exception {
        LocalDate date = LocalDate.now().plusDays(30);
        Long event = event(date, date, 8);
        assign(event, first);
        move(mockMvc, event, second);
        move(auxiliaryOf(building), event, first);

        assertThat(rolesOf(event)).containsExactly("ADMINISTRADOR", "AUXILIAR_AULICO");
    }

    @Test
    @DisplayName("reconstruye desde la auditoría lo mismo que se guardó, por lotes y sin duplicar si se repite")
    void rebuildsFromAudit() throws Exception {
        LocalDate from = LocalDate.now().plusDays(30);
        Long event = event(from, from.plusWeeks(1), 8);
        assign(event, first);
        move(mockMvc, event, second);
        move(auxiliaryOf(building), event, first);
        List<String> recorded = changesOf(event);
        assertThat(recorded).hasSize(2);

        jdbc.update("DELETE FROM cambio_aula WHERE id_evento_academico = ?", event);
        restartRebuild();
        backfill.run(7);
        assertThat(changesOf(event)).isEqualTo(recorded);

        restartRebuild();
        backfill.run(1_000);
        assertThat(changesOf(event)).isEqualTo(recorded);
        assertThat(backfill.run(1_000)).isZero();
    }

    @Test
    @DisplayName("EVT-RN-07: los grupos por fecha suman el total y siguen la próxima clase")
    void groupsByNextDate() throws Exception {
        LocalDate sunday = LocalDate.now().with(TemporalAdjusters.nextOrSame(DayOfWeek.SUNDAY));
        Long next = event(sunday.plusDays(2), sunday.plusDays(2), 8);
        event(sunday.plusDays(3), sunday.plusDays(24), 10);
        event(sunday.plusDays(8), sunday.plusDays(8), 12);
        assign(next, first);

        JsonNode groups = groups();
        assertThat(groups.get("total").asInt()).isEqualTo(3);
        assertThat(countsOf(groups)).containsExactly("THIS_WEEK 0", "NEXT_WEEK 2", "LATER 1", "NO_UPCOMING 0");
        assertThat(groups.get("groups").get(1).get("from").asText()).isEqualTo(sunday.plusDays(1).toString());
        assertThat(groups.get("groups").get(1).get("to").asText()).isEqualTo(sunday.plusDays(7).toString());
        assertThat(eventIds(board("sort", "nextDate,asc")).getFirst()).isEqualTo(next);

        assertThat(countsOf(groups("issues", "UNALLOCATED")))
                .containsExactly("THIS_WEEK 0", "NEXT_WEEK 1", "LATER 1", "NO_UPCOMING 0");
    }

    private void restartRebuild() {
        jdbc.update("""
                UPDATE cambio_aula_reconstruccion SET proxima_rev = (SELECT min(rev) FROM asignacion_aula_aud),
                       ultima_rev = (SELECT max(rev) FROM asignacion_aula_aud)
                """);
    }

    private List<String> changesOf(Long event) {
        return jdbc.queryForList("""
                SELECT concat_ws(' ', operacion_id, id_aula_desde, id_aula_hasta, usuario, rol_autor,
                                 date_trunc('minute', ocurrido_en)) FROM cambio_aula
                WHERE id_evento_academico = ? ORDER BY ocurrido_en
                """, String.class, event);
    }

    private List<String> rolesOf(Long event) {
        return jdbc.queryForList("SELECT rol_autor FROM cambio_aula WHERE id_evento_academico = ? ORDER BY ocurrido_en",
                String.class, event);
    }

    private Long event(LocalDate from, LocalDate to, int hour) {
        return testData.eventoRecurrente(course.subjectId(), course.commissionId(), from.getDayOfWeek(),
                LocalTime.of(hour, 0), 60, from, to, 20);
    }

    private MockMvc auxiliaryOf(Building scope) {
        return mockMvcAsScoped("aux-cambios-" + IntegrationTestData.nextSeq() + "@frc.utn.edu.ar",
                SystemRole.AUXILIAR_AULICO, ScopeType.BUILDING, scope.getId());
    }

    private void assign(Long event, Classroom classroom) throws Exception {
        mockMvc.perform(post("/v1/allocations").contentType(MediaType.APPLICATION_JSON).content(body(event, classroom)))
                .andExpect(status().isCreated());
    }

    private void move(MockMvc mvc, Long event, Classroom classroom) throws Exception {
        mvc.perform(put("/v1/allocations").contentType(MediaType.APPLICATION_JSON).content(body(event, classroom)))
                .andExpect(status().isOk());
    }

    private String body(Long event, Classroom classroom) {
        String occurrences = occurrenceRepository.findByEvent_Id(event).stream()
                .map(o -> o.getId().toString()).collect(Collectors.joining(","));
        return "{\"items\":[{\"occurrenceIds\":[" + occurrences + "],\"classroomId\":" + classroom.getId()
                + "}],\"observation\":\"obra\"}";
    }

    private JsonNode board(String... params) throws Exception {
        return board(mockMvc, params);
    }

    private JsonNode board(MockMvc mvc, String... params) throws Exception {
        return read(mvc, BOARD, params).get("content");
    }

    private JsonNode groups(String... params) throws Exception {
        return read(mockMvc, BOARD + "/groups", params);
    }

    private JsonNode read(MockMvc mvc, String path, String... params) throws Exception {
        MockHttpServletRequestBuilder request = get(path).param("specialty", specialty)
                .param("from", LocalDate.now().toString()).param("to", LocalDate.now().plusDays(90).toString());
        for (int i = 0; i < params.length; i += 2) {
            request.param(params[i], params[i + 1]);
        }
        return objectMapper.readTree(mvc.perform(request).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
    }

    private static JsonNode eventNode(JsonNode content, Long event) {
        for (JsonNode node : content) {
            if (node.get("event").get("id").asLong() == event) {
                return node;
            }
        }
        throw new AssertionError("El evento " + event + " no está en el tablero");
    }

    private static List<Long> eventIds(JsonNode content) {
        return content.findValues("event").stream().filter(n -> n.has("id")).map(n -> n.get("id").asLong()).toList();
    }

    private static List<String> countsOf(JsonNode groups) {
        return groups.get("groups").valueStream()
                .map(g -> g.get("key").asText() + " " + g.get("count").asInt()).toList();
    }
}
