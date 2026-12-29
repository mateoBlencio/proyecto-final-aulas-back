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

    @Test
    @DisplayName("EVT-RN-06: con edificio se cuentan los cambios que salieron de él o llegaron a él, aunque la clase ya no esté")
    void buildingCountsChangesThatLeftOrArrived() throws Exception {
        Building other = testData.edificio();
        Classroom foreign = testData.aula(other, testData.tipoAulaPorDefecto(), 100);
        Building unrelated = testData.edificio();
        LocalDate date = LocalDate.now().plusDays(30);
        Long left = event(date, date, 8);
        Long inside = event(date, date, 10);
        Long outside = event(date, date, 12);
        assign(left, first);
        move(mockMvc, left, second);
        move(mockMvc, left, foreign);
        assign(inside, first);
        assign(outside, foreign);

        JsonNode withChanges = board("buildingId", building.getId().toString(), "minRoomChanges", "1");
        assertThat(eventIds(withChanges)).containsExactly(left);
        assertThat(withChanges.get(0).get("roomChangeCount").asInt()).isEqualTo(2);
        assertThat(withChanges.get(0).get("occurrences").size()).isZero();
        assertThat(withChanges.get(0).get("futureDates").size()).isZero();
        assertThat(withChanges.get(0).get("summary").get("total").asInt()).isZero();
        assertThat(withChanges.get(0).get("nextDate").asText()).isEqualTo(date.toString());
        assertThat(eventIds(board("buildingId", building.getId().toString()))).containsExactly(inside);
        assertThat(eventNode(board("buildingId", other.getId().toString()), left).get("roomChangeCount").asInt())
                .isEqualTo(1);
        assertThat(eventIds(board("buildingId", other.getId().toString()))).containsExactlyInAnyOrder(left, outside);
        assertThat(eventIds(board("buildingId", unrelated.getId().toString(), "minRoomChanges", "1"))).isEmpty();
        assertThat(eventIds(board(auxiliaryOf(building), "minRoomChanges", "1"))).containsExactly(left);
        assertThat(groups("buildingId", building.getId().toString(), "minRoomChanges", "1").get("total").asInt())
                .isEqualTo(1);
    }

    @Test
    @DisplayName("una fecha sin aula no es de ningún edificio, salvo que la clase tenga otra aula en él")
    void unallocatedDatesHaveNoBuilding() throws Exception {
        LocalDate date = LocalDate.now().plusDays(30);
        event(date, date, 8);

        assertThat(eventIds(board("buildingId", building.getId().toString()))).isEmpty();
        assertThat(eventIds(board("buildingId", building.getId().toString(), "issues", "UNALLOCATED"))).isEmpty();
        assertThat(eventIds(board("issues", "UNALLOCATED"))).hasSize(1);
    }

    @Test
    @DisplayName("el edificio tiene que existir y estar en el alcance del usuario")
    void buildingMustBeInScope() throws Exception {
        MockMvc auxiliary = auxiliaryOf(building);

        assertThat(eventIds(board(auxiliary, "buildingId", building.getId().toString()))).isEmpty();
        for (String path : List.of(BOARD, BOARD + "/groups", BOARD + "/by-specialty")) {
            auxiliary.perform(get(path).param("buildingId", testData.edificio().getId().toString()))
                    .andExpect(status().isForbidden());
            mockMvc.perform(get(path).param("buildingId", "999999999")).andExpect(status().isNotFound());
        }
    }

    @Test
    @DisplayName("DSH-RN-05: el tablero y sus grupos cuentan lo mismo que el Dashboard: campus, un edificio y un auxiliar")
    void matchesTheDashboard() throws Exception {
        LocalDate date = LocalDate.now().plusDays(30);
        Building other = testData.edificio();
        Classroom foreign = testData.aula(other, testData.tipoAulaPorDefecto(), 100);
        Classroom foreignSecond = testData.aula(other, testData.tipoAulaPorDefecto(), 100);
        int year = LocalDate.now().getYear() - 1;
        RoomChangeCount campusBefore = sameCount(mockMvc, year, null);

        Long twice = event(date, date, 8);
        Long once = event(date, date, 10);
        Long beforePeriod = event(date, date, 12);
        Long elsewhere = event(date, date, 14);
        for (Long event : List.of(twice, once, beforePeriod)) {
            assign(event, first);
            move(mockMvc, event, second);
        }
        move(mockMvc, twice, foreign);
        assign(elsewhere, foreign);
        move(mockMvc, elsewhere, foreignSecond);
        jdbc.update("UPDATE ocurrencia SET fecha = make_date(?, 9, 15) WHERE id_evento_academico IN (?, ?, ?, ?)", year,
                twice, once, beforePeriod, elsewhere);
        jdbc.update("UPDATE cambio_aula SET ocurrido_en = make_timestamptz(?, 9, 10, 12, 0, 0) "
                + "WHERE id_evento_academico IN (?, ?, ?)", year, twice, once, elsewhere);
        jdbc.update("UPDATE cambio_aula SET ocurrido_en = make_timestamptz(?, 1, 10, 12, 0, 0) "
                + "WHERE id_evento_academico = ?", year, beforePeriod);

        RoomChangeCount campus = sameCount(mockMvc, year, null);
        assertThat(campus.classes() - campusBefore.classes()).isEqualTo(3);
        assertThat(campus.total() - campusBefore.total()).isEqualTo(4);
        assertThat(sameCount(mockMvc, year, building)).isEqualTo(new RoomChangeCount(2, 3));
        assertThat(sameCount(mockMvc, year, other)).isEqualTo(new RoomChangeCount(2, 2));
        assertThat(sameCount(auxiliaryOf(building), year, null)).isEqualTo(new RoomChangeCount(2, 3));
        assertThat(sameCount(auxiliaryOf(building), year, building)).isEqualTo(new RoomChangeCount(2, 3));
        assertThat(sameCount(auxiliaryOf(other), year, null)).isEqualTo(new RoomChangeCount(2, 2));
    }

    private record RoomChangeCount(int classes, int total) {
    }

    private RoomChangeCount sameCount(MockMvc mvc, int year, Building chosen) throws Exception {
        MockHttpServletRequestBuilder dashboardRequest = get("/v1/dashboard/allocations").param("type", "TERM")
                .param("year", "" + year).param("semester", "2");
        if (chosen != null) {
            dashboardRequest.param("buildingId", chosen.getId().toString());
        }
        JsonNode dashboard = json(mvc, dashboardRequest);
        JsonNode content = json(mvc, dashboardLink(BOARD, dashboard.get("period"), chosen).param("size", "1000"));
        JsonNode groups = json(mvc, dashboardLink(BOARD + "/groups", dashboard.get("period"), chosen));

        int classes = dashboard.at("/roomChanges/classes").asInt();
        int total = dashboard.at("/roomChanges/total").asInt();
        assertThat(groups.get("total").asInt()).isEqualTo(classes);
        assertThat(content.at("/page/totalElements").asInt()).isEqualTo(classes);
        assertThat(content.get("content").valueStream().mapToInt(n -> n.get("roomChangeCount").asInt()).sum())
                .isEqualTo(total);
        return new RoomChangeCount(classes, total);
    }

    private static MockHttpServletRequestBuilder dashboardLink(String path, JsonNode period, Building chosen) {
        MockHttpServletRequestBuilder request = get(path).param("onlyFuture", "false")
                .param("from", period.get("from").asText()).param("to", period.get("end").asText())
                .param("roomChangesFrom", period.get("from").asText()).param("roomChangesTo", period.get("to").asText())
                .param("minRoomChanges", "1").param("sort", "roomChangeCount,desc");
        return chosen == null ? request : request.param("buildingId", chosen.getId().toString());
    }

    private JsonNode json(MockMvc mvc, MockHttpServletRequestBuilder request) throws Exception {
        return objectMapper.readTree(mvc.perform(request).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
    }

    @Test
    @DisplayName("la cuenta por especialidad acepta los filtros del tablero y suma lo mismo que los grupos")
    void countsBySpecialtyWithBoardFilters() throws Exception {
        LocalDate date = LocalDate.now().plusDays(30);
        Long moved = event(date, date, 8);
        event(date, date, 10);
        assign(moved, first);
        move(mockMvc, moved, second);

        assertThat(countOfSpecialty()).isEqualTo(2);
        assertThat(countOfSpecialty("minRoomChanges", "1")).isEqualTo(1);
        assertThat(countOfSpecialty("minRoomChanges", "2")).isZero();
        assertThat(countOfSpecialty("issues", "UNALLOCATED")).isEqualTo(1);
        assertThat(countOfSpecialty("issues", "UNALLOCATED", "minRoomChanges", "1")).isZero();
        assertThat(countOfSpecialty("buildingId", building.getId().toString())).isEqualTo(1);
        mockMvc.perform(get(BOARD + "/by-specialty").param("minRoomChanges", "0")).andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("varias especialidades traen los eventos de cualquiera, y un nombre con coma no se parte")
    void severalSpecialties() throws Exception {
        LocalDate date = LocalDate.now().plusDays(30);
        Long own = event(date, date, 8);
        String withComma = "Doctorado en Ingeniería, mención Materiales " + System.nanoTime();
        String plain = specialty;
        course = testData.materiaYComision();
        jdbc.update("""
                UPDATE especialidad SET nombre = ? WHERE id_especialidad = (SELECT p.id_especialidad FROM materia m
                JOIN plan_estudio p ON p.id_plan = m.id_plan WHERE m.id_materia = ?)
                """, withComma, course.subjectId());
        Long comma = event(date, date, 8);

        for (String path : List.of(BOARD, BOARD + "/groups")) {
            assertThat(total(path, withComma)).as(path).isEqualTo(1);
            assertThat(total(path, plain)).as(path).isEqualTo(1);
            assertThat(total(path, plain, withComma)).as(path).isEqualTo(2);
            assertThat(total(path, "Doctorado en Ingeniería")).as(path).isZero();
        }
        assertThat(own).isNotEqualTo(comma);
    }

    private int total(String path, String... specialties) throws Exception {
        JsonNode body = objectMapper.readTree(mockMvc.perform(get(path).param("specialty", specialties))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        return path.equals(BOARD) ? body.at("/page/totalElements").asInt() : body.get("total").asInt();
    }

    private int countOfSpecialty(String... params) throws Exception {
        for (JsonNode count : read(mockMvc, BOARD + "/by-specialty", params)) {
            if (specialty.equals(count.get("specialty").asText())) {
                assertThat(count.get("events").asInt()).isEqualTo(groups(params).get("total").asInt());
                return count.get("events").asInt();
            }
        }
        return 0;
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
