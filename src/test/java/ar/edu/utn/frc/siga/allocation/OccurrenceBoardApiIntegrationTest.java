package ar.edu.utn.frc.siga.allocation;

import ar.edu.utn.frc.siga.AbstractIntegrationTest;
import ar.edu.utn.frc.siga.allocation.repository.AllocationRepository;
import ar.edu.utn.frc.siga.auth.model.SystemRole;
import ar.edu.utn.frc.siga.auth.model.User;
import ar.edu.utn.frc.siga.auth.repository.UserRepository;
import ar.edu.utn.frc.siga.auth.security.JwtService;
import ar.edu.utn.frc.siga.common.security.ScopeType;
import ar.edu.utn.frc.siga.events.dto.request.CreateUniqueEventRequestDto;
import ar.edu.utn.frc.siga.events.model.Occurrence;
import ar.edu.utn.frc.siga.events.model.RecurringEvent;
import ar.edu.utn.frc.siga.events.model.UniqueEventKind;
import ar.edu.utn.frc.siga.events.repository.AcademicEventRepository;
import ar.edu.utn.frc.siga.events.service.AcademicEventService;
import ar.edu.utn.frc.siga.events.service.OccurrenceService;
import ar.edu.utn.frc.siga.events.repository.OccurrenceRepository;
import ar.edu.utn.frc.siga.space.model.Building;
import ar.edu.utn.frc.siga.space.model.Classroom;
import ar.edu.utn.frc.siga.testsupport.IntegrationTestData;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@Import(IntegrationTestData.class)
@DisplayName("GET /v1/allocations/occurrences-board (integración)")
class OccurrenceBoardApiIntegrationTest extends AbstractIntegrationTest {

    private static final String BOARD = "/v1/allocations/occurrences-board";
    private static final String BY_SPECIALTY = BOARD + "/by-specialty";
    private static final LocalTime START = LocalTime.of(9, 0);
    private static final int DURATION = 60;
    private static final AtomicInteger WINDOWS = new AtomicInteger();

    @Autowired
    private IntegrationTestData testData;
    @Autowired
    private AcademicEventService academicEventService;
    @Autowired
    private OccurrenceService occurrenceService;
    @Autowired
    private OccurrenceRepository occurrenceRepository;
    @Autowired
    private AcademicEventRepository eventRepository;
    @Autowired
    private AllocationRepository allocationRepository;
    @Autowired
    private ObjectMapper objectMapper;
    @Autowired
    private ar.edu.utn.frc.siga.academic.service.SubjectService subjectService;
    @Autowired
    private WebApplicationContext webApplicationContext;
    @Autowired
    private JwtService jwtService;
    @Autowired
    private JdbcTemplate jdbcTemplate;
    @Autowired
    private UserRepository userRepository;
    @Autowired
    private PasswordEncoder passwordEncoder;

    private record Window(LocalDate from, LocalDate to) {
        LocalDate day(int offset) {
            return from.plusDays(offset);
        }
    }

    private record Seeded(Long eventId, Long occurrenceId) {}

    private static Window freshWindow() {
        LocalDate from = LocalDate.now().plusYears(12).plusDays(100 + 10L * WINDOWS.getAndIncrement());
        return new Window(from, from.plusDays(9));
    }

    private Seeded seed(IntegrationTestData.SubjectAndCommission sc, LocalDate date, LocalTime start, int enrolled) {
        Long eventId = testData.eventoRecurrente(sc.subjectId(), sc.commissionId(), date.getDayOfWeek(),
                start, DURATION, date, date, enrolled);
        return new Seeded(eventId, occurrenceRepository.findByEvent_Id(eventId).getFirst().getId());
    }

    private Seeded seed(IntegrationTestData.SubjectAndCommission sc, LocalDate date, int enrolled) {
        return seed(sc, date, START, enrolled);
    }

    private void allocate(MockMvc mvc, Long occurrenceId, Classroom classroom, String observation) throws Exception {
        String body = "{\"items\":[{\"occurrenceIds\":[" + occurrenceId + "],\"classroomId\":" + classroom.getId()
                + "}]" + (observation == null ? "" : ",\"observation\":\"" + observation + "\"") + "}";
        mvc.perform(post("/v1/allocations").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated());
    }

    private void allocate(Long occurrenceId, Classroom classroom) throws Exception {
        allocate(mockMvc, occurrenceId, classroom, null);
    }

    private JsonNode board(MockMvc mvc, Window w, String... params) throws Exception {
        MockHttpServletRequestBuilder request = get(BOARD)
                .param("from", w.from().toString()).param("to", w.to().toString());
        for (int i = 0; i < params.length; i += 2) {
            request.param(params[i], params[i + 1]);
        }
        MvcResult result = mvc.perform(request).andExpect(status().isOk()).andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString());
    }

    private JsonNode board(Window w, String... params) throws Exception {
        return board(mockMvc, w, params);
    }

    private static JsonNode eventNode(JsonNode page, Long eventId) {
        for (JsonNode node : page.get("content")) {
            if (node.get("event").get("id").asLong() == eventId) {
                return node;
            }
        }
        return null;
    }

    private static List<Long> eventIds(JsonNode page) {
        List<Long> ids = new ArrayList<>();
        page.get("content").forEach(n -> ids.add(n.get("event").get("id").asLong()));
        return ids;
    }

    private static List<String> issueTypes(JsonNode date) {
        List<String> types = new ArrayList<>();
        date.get("issues").forEach(i -> types.add(i.get("type").asText()));
        return types;
    }

    private static boolean isNullOrAbsent(JsonNode node, String field) {
        JsonNode child = node.get(field);
        return child == null || child.isNull();
    }

    private MockMvc userWithoutRoles() {
        String email = "no-roles-board@frc.utn.edu.ar";
        userRepository.findByEmailAndEnabledTrue(email).orElseGet(() -> userRepository.save(User.builder()
                .email(email)
                .passwordHash(passwordEncoder.encode("integration-test-fixture-password"))
                .enabled(true)
                .firstName("No")
                .lastName("Roles")
                .build()));
        return MockMvcBuilders.webAppContextSetup(webApplicationContext)
                .apply(springSecurity())
                .defaultRequest(get("/").header("Authorization", "Bearer " + jwtService.generateAccessToken(email)))
                .build();
    }

    private MockMvc auxiliaryOf(Building building) {
        return mockMvcAsScoped("aux-board-" + IntegrationTestData.nextSeq() + "@frc.utn.edu.ar",
                SystemRole.AUXILIAR_AULICO, ScopeType.BUILDING, building.getId());
    }

    @Test
    @DisplayName("un usuario sin el permiso CONFLICT_READ recibe 403")
    void userWithoutPermissionGets403() throws Exception {
        Window w = freshWindow();

        userWithoutRoles().perform(get(BOARD).param("from", w.from().toString()).param("to", w.to().toString()))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("principal asignada y espejo sin aula: una fila con 2 slots, UNALLOCATED con 1 aula faltante y la forma content/page")
    void principalAllocatedAndMirrorWithoutRoom() throws Exception {
        Window w = freshWindow();
        Classroom room = testData.aula(testData.edificio(), testData.tipoAulaPorDefecto(), 30);
        Seeded seeded = seed(testData.materiaYComision(), w.day(1), 20);
        allocate(seeded.occurrenceId(), room);
        Long mirrorId = occurrenceService.createSimultaneous(seeded.occurrenceId(), 1).getFirst();

        JsonNode page = board(w);

        assertThat(page.get("page").get("totalElements").asInt()).isGreaterThanOrEqualTo(1);
        JsonNode event = eventNode(page, seeded.eventId());
        assertThat(event).isNotNull();
        assertThat(event.get("occurrences")).hasSize(1);
        JsonNode date = event.get("occurrences").get(0);
        assertThat(date.get("date").asText()).isEqualTo(w.day(1).toString());
        assertThat(date.get("requiredRooms").asInt()).isEqualTo(2);
        assertThat(date.get("slots")).hasSize(2);
        JsonNode first = date.get("slots").get(0);
        JsonNode second = date.get("slots").get(1);
        assertThat(first.get("occurrenceId").asLong()).isEqualTo(seeded.occurrenceId());
        assertThat(first.get("roomSlot").asInt()).isEqualTo(1);
        assertThat(first.get("allocation").get("classroomId").asLong()).isEqualTo(room.getId());
        assertThat(second.get("occurrenceId").asLong()).isEqualTo(mirrorId);
        assertThat(second.get("roomSlot").asInt()).isEqualTo(2);
        assertThat(isNullOrAbsent(second, "allocation")).isTrue();
        assertThat(date.get("issues")).hasSize(1);
        JsonNode issue = date.get("issues").get(0);
        assertThat(issue.get("type").asText()).isEqualTo("UNALLOCATED");
        assertThat(issue.get("missingRooms").asInt()).isEqualTo(1);
        assertThat(event.get("summary").get("total").asInt()).isEqualTo(1);
        assertThat(event.get("summary").get("unallocated").asInt()).isEqualTo(1);
    }

    @Test
    @DisplayName("un solape tolerado creado por la API aparece como OVERLAP en los dos eventos, con el otro evento en withEvent")
    void toleratedOverlapCreatedByApiIsListed() throws Exception {
        Window w = freshWindow();
        Classroom room = testData.aula(testData.edificio(), testData.tipoAulaPorDefecto(), 100);
        Seeded a = seed(testData.materiaYComision(), w.day(1), LocalTime.of(9, 0), 20);
        Seeded b = seed(testData.materiaYComision(), w.day(1), LocalTime.of(9, 30), 20);
        allocate(a.occurrenceId(), room);
        allocate(mockMvc, b.occurrenceId(), room, "solape tolerado, autorizado para este caso");

        JsonNode page = board(w);

        JsonNode dateA = eventNode(page, a.eventId()).get("occurrences").get(0);
        JsonNode dateB = eventNode(page, b.eventId()).get("occurrences").get(0);
        assertThat(issueTypes(dateA)).containsExactly("OVERLAP");
        assertThat(issueTypes(dateB)).containsExactly("OVERLAP");
        JsonNode overlapA = dateA.get("issues").get(0);
        JsonNode overlapB = dateB.get("issues").get(0);
        assertThat(overlapA.get("withEvent").get("id").asLong()).isEqualTo(b.eventId());
        assertThat(overlapA.get("occurrenceId").asLong()).isEqualTo(a.occurrenceId());
        assertThat(overlapA.get("classroomId").asLong()).isEqualTo(room.getId());
        assertThat(overlapB.get("withEvent").get("id").asLong()).isEqualTo(a.eventId());
        assertThat(overlapB.get("occurrenceId").asLong()).isEqualTo(b.occurrenceId());
        assertThat(eventNode(page, a.eventId()).get("summary").get("overlap").asInt()).isEqualTo(1);
    }

    @Test
    @DisplayName("un auxiliar con alcance de edificio no ve el slot de otro edificio ni la fecha que solo tiene slots ajenos, y ve la fecha sin aula")
    void buildingScopeHidesSlotsOfOtherBuildings() throws Exception {
        Window w = freshWindow();
        Building a = testData.edificio();
        Building b = testData.edificio();
        Classroom roomA = testData.aula(a, testData.tipoAulaPorDefecto(), 40);
        Classroom roomB = testData.aula(b, testData.tipoAulaPorDefecto(), 40);
        Seeded split = seed(testData.materiaYComision(), w.day(1), 20);
        allocate(split.occurrenceId(), roomA);
        Long mirrorId = occurrenceService.createSimultaneous(split.occurrenceId(), 1).getFirst();
        allocate(mirrorId, roomB);
        Seeded onlyInB = seed(testData.materiaYComision(), w.day(2), 20);
        allocate(onlyInB.occurrenceId(), roomB);
        Seeded withoutRoom = seed(testData.materiaYComision(), w.day(3), 20);

        JsonNode asAuxiliary = board(auxiliaryOf(a), w);
        JsonNode asSubsecretaria = board(w);

        JsonNode splitDate = eventNode(asAuxiliary, split.eventId()).get("occurrences").get(0);
        assertThat(splitDate.get("slots")).hasSize(1);
        assertThat(splitDate.get("slots").get(0).get("allocation").get("classroomId").asLong())
                .isEqualTo(roomA.getId());
        assertThat(eventNode(asAuxiliary, onlyInB.eventId())).isNull();
        JsonNode unallocatedDate = eventNode(asAuxiliary, withoutRoom.eventId()).get("occurrences").get(0);
        assertThat(issueTypes(unallocatedDate)).containsExactly("UNALLOCATED");
        assertThat(eventNode(asSubsecretaria, split.eventId()).get("occurrences").get(0).get("slots")).hasSize(2);
        assertThat(eventNode(asSubsecretaria, onlyInB.eventId())).isNotNull();
    }

    @Test
    @DisplayName("sort inexistente, 'to' anterior a 'from' y un valor de 'issues' inválido (solo o junto a uno válido) responden 400")
    void invalidParametersReturn400() throws Exception {
        Window w = freshWindow();
        String from = w.from().toString();
        String to = w.to().toString();

        mockMvc.perform(get(BOARD).param("from", from).param("to", to).param("sort", "foo"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("Invalid sort property"));
        mockMvc.perform(get(BOARD).param("from", to).param("to", from))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("Invalid date range"));
        mockMvc.perform(get(BOARD).param("from", from).param("to", to).param("issues", "FOO"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("Parámetro con tipo inválido"))
                .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.containsString("issues")));
        mockMvc.perform(get(BOARD).param("from", from).param("to", to).param("issues", "UNALLOCATED,FOO"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("Parámetro con tipo inválido"))
                .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.containsString("issues")));
    }

    @Test
    @DisplayName("con 3 eventos que coinciden y size=2, la página 0 trae 2, la 1 trae 1 y totalElements es 3")
    void paginatesByEvent() throws Exception {
        Window w = freshWindow();
        var sc = testData.materiaYComision();
        List<Long> eventIds = new ArrayList<>();
        for (int i = 1; i <= 3; i++) {
            eventIds.add(seed(sc, w.day(i), 20).eventId());
        }
        String specialty = academicEventService.findById(eventIds.getFirst()).subject().studyPlan().specialty().name();

        JsonNode page0 = board(w, "specialty", specialty, "size", "2", "page", "0");
        JsonNode page1 = board(w, "specialty", specialty, "size", "2", "page", "1");

        assertThat(page0.get("content")).hasSize(2);
        assertThat(page0.get("page").get("totalElements").asInt()).isEqualTo(3);
        assertThat(page1.get("content")).hasSize(1);
        List<Long> seen = new ArrayList<>(eventIds(page0));
        seen.addAll(eventIds(page1));
        assertThat(seen).containsExactlyInAnyOrderElementsOf(eventIds);
    }

    @Test
    @DisplayName("issues en un solo parámetro separado por comas filtra con OR; uno solo filtra por ese tipo")
    void issuesAsCommaSeparatedSingleParameter() throws Exception {
        Window w = freshWindow();
        Building building = testData.edificio();
        Classroom big = testData.aula(building, testData.tipoAulaPorDefecto(), 100);
        Classroom small = testData.aula(building, testData.tipoAulaPorDefecto(), 10);
        Seeded unallocated = seed(testData.materiaYComision(), w.day(1), 20);
        Seeded overcrowded = seed(testData.materiaYComision(), w.day(2), 50);
        allocate(overcrowded.occurrenceId(), small);
        Seeded ok = seed(testData.materiaYComision(), w.day(3), 20);
        allocate(ok.occurrenceId(), big);

        JsonNode unfiltered = board(w);
        JsonNode both = board(w, "issues", "UNALLOCATED,OVERCROWDED");
        JsonNode onlyUnallocated = board(w, "issues", "UNALLOCATED");

        assertThat(eventIds(unfiltered)).contains(unallocated.eventId(), overcrowded.eventId(), ok.eventId());
        assertThat(eventNode(unfiltered, ok.eventId()).get("occurrences").get(0).get("issues")).isEmpty();
        assertThat(eventIds(both)).contains(unallocated.eventId(), overcrowded.eventId())
                .doesNotContain(ok.eventId());
        assertThat(eventIds(onlyUnallocated)).contains(unallocated.eventId())
                .doesNotContain(overcrowded.eventId(), ok.eventId());
        JsonNode overcrowdedIssue = eventNode(both, overcrowded.eventId()).get("occurrences").get(0).get("issues").get(0);
        assertThat(overcrowdedIssue.get("type").asText()).isEqualTo("OVERCROWDED");
        assertThat(overcrowdedIssue.get("enrolled").asInt()).isEqualTo(50);
        assertThat(overcrowdedIssue.get("capacity").asInt()).isEqualTo(10);
        assertThat(overcrowdedIssue.get("overcrowdedBy").asInt()).isEqualTo(40);
    }

    @Test
    @DisplayName("liberar con POST /releases deja el slot ROOM_RELEASED con el aula anterior; revertir lo deja NEEDS_ROOM sin aula y con la misma aula anterior")
    void releasedAndRevertedSlotKeepsPreviousClassroom() throws Exception {
        Window w = freshWindow();
        Classroom room = testData.aula(testData.edificio(), testData.tipoAulaPorDefecto(), 40);
        Seeded seeded = seed(testData.materiaYComision(), w.day(1), 20);
        allocate(seeded.occurrenceId(), room);

        mockMvc.perform(post("/v1/allocations/releases").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"items\":[{\"occurrenceIds\":[" + seeded.occurrenceId()
                                + "]}],\"reason\":\"VIRTUAL_CLASS\",\"note\":\"cursado virtual\"}"))
                .andExpect(status().isOk());
        JsonNode released = eventNode(board(w), seeded.eventId()).get("occurrences").get(0);
        JsonNode releasedFiltered = board(w, "issues", "RELEASED");

        JsonNode releasedSlot = released.get("slots").get(0);
        assertThat(releasedSlot.get("status").asText()).isEqualTo("ROOM_RELEASED");
        assertThat(releasedSlot.get("releaseReason").asText()).isEqualTo("VIRTUAL_CLASS");
        assertThat(releasedSlot.get("releaseNote").asText()).isEqualTo("cursado virtual");
        assertThat(isNullOrAbsent(releasedSlot, "allocation")).isTrue();
        assertThat(releasedSlot.get("previousClassroom").get("classroomId").asLong()).isEqualTo(room.getId());
        assertThat(released.get("requiredRooms").asInt()).isZero();
        assertThat(released.get("issues")).isEmpty();
        assertThat(eventIds(releasedFiltered)).contains(seeded.eventId());

        mockMvc.perform(delete("/v1/allocations/releases").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"items\":[{\"occurrenceIds\":[" + seeded.occurrenceId() + "]}]}"))
                .andExpect(status().isOk());
        JsonNode reverted = eventNode(board(w), seeded.eventId()).get("occurrences").get(0);

        JsonNode revertedSlot = reverted.get("slots").get(0);
        assertThat(revertedSlot.get("status").asText()).isEqualTo("NEEDS_ROOM");
        assertThat(isNullOrAbsent(revertedSlot, "allocation")).isTrue();
        assertThat(isNullOrAbsent(revertedSlot, "releaseReason")).isTrue();
        assertThat(revertedSlot.get("previousClassroom").get("classroomId").asLong()).isEqualTo(room.getId());
        assertThat(issueTypes(reverted)).containsExactly("UNALLOCATED");
    }

    private static CreateUniqueEventRequestDto uniqueEvent(UniqueEventKind kind, Long subjectId,
                                                            Long commissionId, LocalDate date) {
        return new CreateUniqueEventRequestDto(kind, subjectId, commissionId, date, START,
                DURATION, 20, null, false, false, null, null, null);
    }

    private String specialtyOf(IntegrationTestData.SubjectAndCommission sc) {
        return subjectService.findById(sc.subjectId()).studyPlan().specialty().name();
    }

    private List<JsonNode> specialtyCounts(MockMvc mvc, Window w, String... params) throws Exception {
        MockHttpServletRequestBuilder request = get(BY_SPECIALTY).param("issues", "UNALLOCATED")
                .param("from", w.from().toString()).param("to", w.to().toString());
        for (int i = 0; i < params.length; i += 2) {
            request.param(params[i], params[i + 1]);
        }
        MvcResult result = mvc.perform(request).andExpect(status().isOk()).andReturn();
        List<JsonNode> counts = new ArrayList<>();
        objectMapper.readTree(result.getResponse().getContentAsString()).forEach(counts::add);
        return counts;
    }

    private static long countOf(List<JsonNode> counts, String specialty) {
        return counts.stream()
                .filter(c -> specialty.equals(c.get("specialty").asText()))
                .mapToLong(c -> c.get("events").asLong())
                .sum();
    }

    private void assertMatchesBoard(MockMvc mvc, Window w, List<String> specialties, String... params)
            throws Exception {
        List<JsonNode> counts = specialtyCounts(mvc, w, params);
        for (String specialty : specialties) {
            List<String> boardParams = new ArrayList<>(List.of(params));
            boardParams.addAll(List.of("issues", "UNALLOCATED", "specialty", specialty, "size", "1"));
            JsonNode page = board(mvc, w, boardParams.toArray(String[]::new));
            assertThat(countOf(counts, specialty)).as(specialty)
                    .isEqualTo(page.get("page").get("totalElements").asLong());
        }
    }

    @Test
    @DisplayName("nextUnallocatedDate y futureDates describen todas las fechas futuras aunque 'issues' recorte occurrences")
    void nextUnallocatedDateAndFutureDatesIgnoreTheIssuesFilter() throws Exception {
        LocalDate from = LocalDate.now().plusYears(6);
        Window w = new Window(from, from.plusDays(27));
        var sc = testData.materiaYComision();
        Long eventId = testData.eventoRecurrente(sc.subjectId(), sc.commissionId(), from.getDayOfWeek(), START,
                DURATION, w.from(), w.to(), 20);
        List<Long> occurrenceIds = occurrenceRepository.findByEvent_Id(eventId).stream()
                .sorted(Comparator.comparing(Occurrence::getDate))
                .map(Occurrence::getId)
                .toList();
        assertThat(occurrenceIds).hasSize(4);
        allocate(occurrenceIds.get(0), testData.aula(testData.edificio(), testData.tipoAulaPorDefecto(), 100));
        release(occurrenceIds.get(1));

        JsonNode event = eventNode(board(w, "issues", "UNALLOCATED"), eventId);

        assertThat(event.get("occurrences")).hasSize(2);
        assertThat(event.get("nextUnallocatedDate").asText()).isEqualTo(w.day(14).toString());
        List<String> futureDates = new ArrayList<>();
        event.get("futureDates").forEach(d -> futureDates.add(d.get("date").asText() + " " + d.get("room").asText()));
        assertThat(futureDates).containsExactly(w.day(0) + " ALLOCATED", w.day(7) + " RELEASED",
                w.day(14) + " UNALLOCATED", w.day(21) + " UNALLOCATED");
    }

    @Test
    @DisplayName("sort=nextUnallocatedDate pagina sin repetir ni omitir con fechas empatadas, y deja al final los eventos sin fechas sin aula en ambos sentidos")
    void sortsByNextUnallocatedDateAcrossPages() throws Exception {
        Window w = freshWindow();
        var sc = testData.materiaYComision();
        String specialty = specialtyOf(sc);
        long later = seed(sc, w.day(5), 20).eventId();
        Seeded allocated = seed(sc, w.day(1), 20);
        allocate(allocated.occurrenceId(), testData.aula(testData.edificio(), testData.tipoAulaPorDefecto(), 100));
        long firstTie = seed(sc, w.day(2), LocalTime.of(8, 0), 20).eventId();
        long secondTie = seed(sc, w.day(2), LocalTime.of(10, 0), 20).eventId();
        long thirdTie = seed(sc, w.day(2), LocalTime.of(12, 0), 20).eventId();

        assertThat(pagedIds(w, specialty, "nextUnallocatedDate,asc"))
                .containsExactly(firstTie, secondTie, thirdTie, later, allocated.eventId());
        assertThat(pagedIds(w, specialty, "nextUnallocatedDate,desc"))
                .containsExactly(later, firstTie, secondTie, thirdTie, allocated.eventId());
        assertThat(board(w, "specialty", specialty, "sort", "nextUnallocatedDate,asc", "size", "10")
                .get("content").get(4).get("nextUnallocatedDate").isNull()).isTrue();
    }

    private List<Long> pagedIds(Window w, String specialty, String sort) throws Exception {
        List<Long> ids = new ArrayList<>();
        for (int page = 0; page < 3; page++) {
            ids.addAll(eventIds(board(w, "specialty", specialty, "sort", sort, "size", "2",
                    "page", String.valueOf(page))));
        }
        return ids;
    }

    @Test
    @DisplayName("nextUnallocatedDate solo ordena el tablero: /conflicts y /releases lo rechazan con 400")
    void nextUnallocatedDateOnlySortsTheBoard() throws Exception {
        mockMvc.perform(get(BOARD).param("sort", "nextUnallocatedDate,asc")).andExpect(status().isOk());
        mockMvc.perform(get("/v1/allocations/conflicts").param("sort", "nextUnallocatedDate,asc"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get("/v1/allocations/releases").param("sort", "nextUnallocatedDate,asc"))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("el conteo por especialidad coincide con el tablero filtrado, con cada filtro y con el alcance por edificio")
    void countsUnallocatedEventsBySpecialty() throws Exception {
        Window w = freshWindow();
        Building own = testData.edificio();
        Building foreign = testData.edificio();
        var first = testData.materiaYComision();
        var second = testData.materiaYComision();
        var third = testData.materiaYComision();
        seed(first, w.day(1), 20);
        testData.eventoRecurrente(first.subjectId(), first.commissionId(), w.day(2).getDayOfWeek(), START, DURATION,
                w.day(2), w.day(9), 20);
        seed(second, w.day(1), 20);
        allocate(seed(second, w.day(3), 20).occurrenceId(),
                testData.aula(own, testData.tipoAulaPorDefecto(), 100));
        release(seed(second, w.day(4), 20).occurrenceId());
        Classroom closing = testData.aula(foreign, testData.tipoAulaPorDefecto(), 100);
        allocate(seed(third, w.day(1), 20).occurrenceId(), closing);
        mockMvc.perform(delete("/v1/classrooms/{id}/activation", closing.getId())).andExpect(status().isOk());
        academicEventService.createUniqueEvent(uniqueEvent(UniqueEventKind.PARCIAL, second.subjectId(),
                second.commissionId(), w.day(5)));
        academicEventService.createUniqueEvent(uniqueEvent(UniqueEventKind.CONFERENCIA, null, null,
                w.day(5)));
        List<String> specialties = List.of(specialtyOf(first), specialtyOf(second), specialtyOf(third));
        MockMvc auxiliary = auxiliaryOf(own);

        List<JsonNode> all = specialtyCounts(mockMvc, w);
        assertThat(specialties).extracting(s -> countOf(all, s)).containsExactly(2L, 2L, 1L);
        assertThat(all).filteredOn(c -> c.get("specialty").isNull())
                .extracting(c -> c.get("events").asLong()).containsExactly(1L);
        assertThat(all.getLast().get("specialty").isNull()).isTrue();
        List<JsonNode> scoped = specialtyCounts(auxiliary, w);
        assertThat(specialties).extracting(s -> countOf(scoped, s)).containsExactly(2L, 2L, 0L);

        String commission = academicEventService.findById(eventIds(board(w, "specialty", specialties.getFirst()))
                .getFirst()).commission().courseCode();
        for (MockMvc mvc : List.of(mockMvc, auxiliary)) {
            assertMatchesBoard(mvc, w, specialties);
            assertMatchesBoard(mvc, w, specialties, "dayOfWeek", w.day(1).getDayOfWeek().name());
            assertMatchesBoard(mvc, w, specialties, "dayOfWeek", w.day(5).getDayOfWeek().name());
            assertMatchesBoard(mvc, w, specialties, "q", " matería-it ");
            assertMatchesBoard(mvc, w, specialties, "q", commission.toLowerCase());
            assertMatchesBoard(mvc, w, specialties, "q", specialties.get(1));
            assertMatchesBoard(mvc, w, specialties, "q", "%");
            assertMatchesBoard(mvc, w, specialties, "onlyFuture", "false");
        }
        assertThat(countOf(specialtyCounts(mockMvc, w, "q", commission), specialties.getFirst())).isEqualTo(2);
        assertThat(countOf(specialtyCounts(mockMvc, w, "q", commission), specialties.get(1))).isZero();
    }

    @Test
    @DisplayName("el conteo por especialidad excluye la clase de hoy ya empezada, salvo con onlyFuture=false")
    void specialtyCountsSkipClassesAlreadyStarted() throws Exception {
        LocalDate today = LocalDate.now();
        Window w = new Window(today, today);
        var sc = testData.materiaYComision();
        Seeded started = seed(sc, freshWindow().day(1), 20);
        jdbcTemplate.update("UPDATE evento_academico SET hora_inicio = '00:00' WHERE id_evento_academico = ?",
                started.eventId());
        jdbcTemplate.update("UPDATE ocurrencia SET fecha = ? WHERE id_ocurrencia = ?", today, started.occurrenceId());
        String specialty = specialtyOf(sc);

        assertThat(countOf(specialtyCounts(mockMvc, w), specialty)).isZero();
        assertThat(countOf(specialtyCounts(mockMvc, w, "onlyFuture", "false"), specialty)).isEqualTo(1);
        assertMatchesBoard(mockMvc, w, List.of(specialty));
        assertMatchesBoard(mockMvc, w, List.of(specialty), "onlyFuture", "false");
    }

    @Test
    @DisplayName("un auxiliar cuenta la fecha con un aula propia aunque la que falta sea de un edificio ajeno")
    void specialtyCountsIncludeDatesWithAnOwnRoom() throws Exception {
        Window w = freshWindow();
        Building own = testData.edificio();
        Classroom foreignRoom = testData.aula(testData.edificio(), testData.tipoAulaPorDefecto(), 100);
        var shared = testData.materiaYComision();
        var foreignOnly = testData.materiaYComision();
        Seeded principal = seed(shared, w.day(1), 20);
        allocate(principal.occurrenceId(), testData.aula(own, testData.tipoAulaPorDefecto(), 100));
        releaseByDeactivation(occurrenceService.createSimultaneous(principal.occurrenceId(), 1).getFirst(), foreignRoom);
        releaseByDeactivation(seed(foreignOnly, w.day(1), 20).occurrenceId(), foreignRoom);
        MockMvc auxiliary = auxiliaryOf(own);

        List<JsonNode> counts = specialtyCounts(auxiliary, w);

        assertThat(countOf(counts, specialtyOf(shared))).isEqualTo(1);
        assertThat(countOf(counts, specialtyOf(foreignOnly))).isZero();
        assertMatchesBoard(auxiliary, w, List.of(specialtyOf(shared), specialtyOf(foreignOnly)));
    }

    private void releaseByDeactivation(Long occurrenceId, Classroom previous) {
        jdbcTemplate.update("""
                UPDATE ocurrencia SET estado = 'ROOM_RELEASED', motivo_liberacion = 'CLASSROOM_DEACTIVATED',
                       id_aula_anterior = ? WHERE id_ocurrencia = ?
                """, previous.getId(), occurrenceId);
    }

    @Test
    @DisplayName("el conteo por especialidad exige CONFLICT_READ y rechaza 'to' anterior a 'from'")
    void specialtyCountsRequirePermissionAndValidRange() throws Exception {
        Window w = freshWindow();

        userWithoutRoles().perform(get(BY_SPECIALTY)).andExpect(status().isForbidden());
        mockMvc.perform(get(BY_SPECIALTY).param("from", w.to().toString()).param("to", w.from().toString()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("Invalid date range"));
    }

    private void release(Long occurrenceId) throws Exception {
        mockMvc.perform(post("/v1/allocations/releases").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"items\":[{\"occurrenceIds\":[" + occurrenceId
                                + "]}],\"reason\":\"VIRTUAL_CLASS\",\"note\":\"cursado virtual\"}"))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("una clase liberada por la baja de su aula sale con issues=UNALLOCATED, slot ROOM_RELEASED con CLASSROOM_DEACTIVATED y requiredRooms 1")
    void deactivationReleaseIsListedAsUnallocated() throws Exception {
        Window w = freshWindow();
        Classroom room = testData.aula(testData.edificio(), testData.tipoAulaPorDefecto(), 100);
        Seeded seeded = seed(testData.materiaYComision(), w.day(2), 20);
        allocate(seeded.occurrenceId(), room);

        mockMvc.perform(delete("/v1/classrooms/{id}/activation", room.getId())).andExpect(status().isOk());

        assertThat(allocationRepository.findEventIdsWithUnallocatedOccurrencesBetween(w.from(), w.to()))
                .contains(seeded.eventId());
        JsonNode event = eventNode(board(w, "issues", "UNALLOCATED"), seeded.eventId());
        assertThat(event).isNotNull();
        JsonNode date = event.get("occurrences").get(0);
        assertThat(issueTypes(date)).containsExactly("UNALLOCATED");
        assertThat(date.get("requiredRooms").asInt()).isEqualTo(1);
        JsonNode slot = date.get("slots").get(0);
        assertThat(slot.get("status").asText()).isEqualTo("ROOM_RELEASED");
        assertThat(slot.get("releaseReason").asText()).isEqualTo("CLASSROOM_DEACTIVATED");
    }

    @Test
    @DisplayName("findEventIdsWithUnallocatedOccurrencesBetween: incluye los bordes from y to, excluye el día anterior y el posterior, las ocurrencias con aula y las liberadas, y no repite eventos")
    void unallocatedCandidatesQueryRespectsRangeAndStatus() throws Exception {
        Window w = freshWindow();
        Classroom room = testData.aula(testData.edificio(), testData.tipoAulaPorDefecto(), 100);
        Seeded beforeFrom = seed(testData.materiaYComision(), w.day(0), 20);
        Seeded atFrom = seed(testData.materiaYComision(), w.day(1), 20);
        occurrenceService.createSimultaneous(atFrom.occurrenceId(), 1);
        Seeded atTo = seed(testData.materiaYComision(), w.day(5), 20);
        Seeded afterTo = seed(testData.materiaYComision(), w.day(6), 20);
        Seeded allocated = seed(testData.materiaYComision(), w.day(3), 20);
        allocate(allocated.occurrenceId(), room);
        Seeded released = seed(testData.materiaYComision(), w.day(3), LocalTime.of(14, 0), 20);
        allocate(released.occurrenceId(), room);
        release(released.occurrenceId());

        List<Long> eventIds = allocationRepository.findEventIdsWithUnallocatedOccurrencesBetween(w.day(1), w.day(5));

        assertThat(eventIds).contains(atFrom.eventId(), atTo.eventId())
                .doesNotContain(beforeFrom.eventId(), afterTo.eventId(), allocated.eventId(), released.eventId());
        assertThat(eventIds).filteredOn(atFrom.eventId()::equals).hasSize(1);
    }

    @Test
    @DisplayName("findOccurrenceIdsAllocatedAt: cruza aula y fecha por posición (aula A el día 1, aula B el día 2), no como producto cartesiano")
    void occurrencesAllocatedAtZipsClassroomsAndDates() throws Exception {
        Window w = freshWindow();
        Building building = testData.edificio();
        Classroom roomA = testData.aula(building, testData.tipoAulaPorDefecto(), 100);
        Classroom roomB = testData.aula(building, testData.tipoAulaPorDefecto(), 100);
        Seeded a1 = seed(testData.materiaYComision(), w.day(1), 20);
        Seeded a2 = seed(testData.materiaYComision(), w.day(2), 20);
        Seeded b1 = seed(testData.materiaYComision(), w.day(1), 20);
        Seeded b2 = seed(testData.materiaYComision(), w.day(2), 20);
        allocate(a1.occurrenceId(), roomA);
        allocate(a2.occurrenceId(), roomA);
        allocate(b1.occurrenceId(), roomB);
        allocate(b2.occurrenceId(), roomB);

        List<Long> ids = allocationRepository.findOccurrenceIdsAllocatedAt(
                new Long[]{roomA.getId(), roomB.getId()}, new LocalDate[]{w.day(1), w.day(2)});

        assertThat(ids).containsExactlyInAnyOrder(a1.occurrenceId(), b2.occurrenceId());
    }

    @Test
    @DisplayName("findOccurrenceIdsAllocatedAt: un par aula/fecha repetido no duplica las ocurrencias")
    void occurrencesAllocatedAtWithRepeatedPair() throws Exception {
        Window w = freshWindow();
        Classroom room = testData.aula(testData.edificio(), testData.tipoAulaPorDefecto(), 100);
        Seeded seeded = seed(testData.materiaYComision(), w.day(1), 20);
        allocate(seeded.occurrenceId(), room);

        List<Long> ids = allocationRepository.findOccurrenceIdsAllocatedAt(
                new Long[]{room.getId(), room.getId()}, new LocalDate[]{w.day(1), w.day(1)});

        assertThat(ids).containsExactly(seeded.occurrenceId());
    }

    @Test
    @DisplayName("issues=UNALLOCATED: OVERLAP contra un evento sin fechas sin aula, con withEvent completo e igual al del tablero sin filtro")
    void unallocatedFilterShowsOverlapAgainstNonCandidateEvent() throws Exception {
        Window w = freshWindow();
        Classroom room = testData.aula(testData.edificio(), testData.tipoAulaPorDefecto(), 100);
        Seeded candidate = seed(testData.materiaYComision(), w.day(1), LocalTime.of(9, 0), 20);
        allocate(candidate.occurrenceId(), room);
        occurrenceService.createSimultaneous(candidate.occurrenceId(), 1);
        Seeded other = seed(testData.materiaYComision(), w.day(1), LocalTime.of(9, 30), 20);
        allocate(mockMvc, other.occurrenceId(), room, "solape tolerado, autorizado para este caso");

        JsonNode onlyUnallocated = board(w, "issues", "UNALLOCATED");
        JsonNode unfiltered = board(w);

        assertThat(eventNode(onlyUnallocated, other.eventId())).isNull();
        JsonNode event = eventNode(onlyUnallocated, candidate.eventId());
        JsonNode date = event.get("occurrences").get(0);
        assertThat(issueTypes(date)).containsExactly("UNALLOCATED", "OVERLAP");
        JsonNode overlap = date.get("issues").get(1);
        assertThat(overlap.get("occurrenceId").asLong()).isEqualTo(candidate.occurrenceId());
        assertThat(overlap.get("classroomId").asLong()).isEqualTo(room.getId());
        assertThat(overlap.get("withEvent").get("id").asLong()).isEqualTo(other.eventId());
        assertThat(overlap.get("withEvent").get("subject").get("id").isNull()).isFalse();
        assertThat(event.get("summary").get("overlap").asInt()).isEqualTo(1);
        assertThat(event).isEqualTo(eventNode(unfiltered, candidate.eventId()));
    }

    private void suspendSubject(Long subjectId) {
        subjectService.deactivate(subjectId);
    }

    @Test
    @DisplayName("un evento suspendido sin aula no aparece como candidato del tablero")
    void suspendedEventWithoutRoomIsNotACandidate() throws Exception {
        Window w = freshWindow();
        var sc = testData.materiaYComision();
        Seeded seeded = seed(sc, w.day(1), 20);
        assertThat(eventNode(board(w, "issues", "UNALLOCATED"), seeded.eventId())).isNotNull();

        suspendSubject(sc.subjectId());

        assertThat(eventNode(board(w), seeded.eventId())).isNull();
    }

    @Test
    @DisplayName("issues=UNALLOCATED: un evento suspendido con clases sin aula a ambos lados de la baja muestra solo las anteriores")
    void suspendedEventWithUnallocatedDatesShowsOnlyThoseBeforeTheBaja() throws Exception {
        LocalDate today = LocalDate.now();
        var sc = testData.materiaYComision();
        RecurringEvent event = eventRepository.save(RecurringEvent.builder()
                .enrolled(20).startTime(START).duration(java.time.Duration.ofMinutes(DURATION))
                .dayOfWeek(today.getDayOfWeek()).startDate(today.minusWeeks(1)).endDate(today.plusWeeks(2))
                .subjectId(sc.subjectId()).commissionId(sc.commissionId()).build());
        occurrenceRepository.saveAll(event.toOccurrences());
        // La ventana contiene a hoy: otras clases dejan eventos sin aula ahí y el tablero pagina de a 20 por id.
        // La especialidad es propia de este evento y lo deja siempre en la primera página.
        String specialty = academicEventService.findById(event.getId()).subject().studyPlan().specialty().name();
        Window w = new Window(today.minusWeeks(1), today.plusWeeks(2));
        JsonNode before = eventNode(
                board(w, "issues", "UNALLOCATED", "onlyFuture", "false", "specialty", specialty), event.getId());
        assertThat(datesOf(before)).containsExactly(today.minusWeeks(1).toString(), today.toString(),
                today.plusWeeks(1).toString(), today.plusWeeks(2).toString());

        suspendSubject(sc.subjectId());

        JsonNode after = eventNode(
                board(w, "issues", "UNALLOCATED", "onlyFuture", "false", "specialty", specialty), event.getId());
        assertThat(datesOf(after)).containsExactly(today.minusWeeks(1).toString());
    }

    private static List<String> datesOf(JsonNode event) {
        List<String> dates = new ArrayList<>();
        event.get("occurrences").forEach(d -> dates.add(d.get("date").asText()));
        return dates;
    }

    @Test
    @DisplayName("una asignación suspendida deja de marcar OVERLAP sobre un evento visible que comparte aula y horario")
    void suspendedAllocationDoesNotMarkOverlapOnVisibleEvent() throws Exception {
        Window w = freshWindow();
        Classroom room = testData.aula(testData.edificio(), testData.tipoAulaPorDefecto(), 100);
        var scSuspended = testData.materiaYComision();
        Seeded suspended = seed(scSuspended, w.day(1), LocalTime.of(9, 0), 20);
        Seeded visible = seed(testData.materiaYComision(), w.day(1), LocalTime.of(9, 30), 20);
        allocate(suspended.occurrenceId(), room);
        allocate(mockMvc, visible.occurrenceId(), room, "solape tolerado, autorizado para este caso");
        JsonNode before = eventNode(board(w, "issues", "OVERLAP"), visible.eventId()).get("occurrences").get(0);
        assertThat(issueTypes(before)).containsExactly("OVERLAP");

        suspendSubject(scSuspended.subjectId());

        JsonNode page = board(w);
        assertThat(eventNode(page, suspended.eventId())).isNull();
        JsonNode after = eventNode(page, visible.eventId()).get("occurrences").get(0);
        assertThat(issueTypes(after)).doesNotContain("OVERLAP");
    }

    @Test
    @DisplayName("el tablero deja de mostrar el evento suspendido en la consulta siguiente a la baja, con la misma ventana ya cacheada")
    void suspendedEventDisappearsFromAlreadyCachedBoard() throws Exception {
        Window w = freshWindow();
        var sc = testData.materiaYComision();
        Seeded seeded = seed(sc, w.day(1), 20);
        String specialty = academicEventService.findById(seeded.eventId()).subject().studyPlan().specialty().name();
        assertThat(eventNode(board(w, "specialty", specialty), seeded.eventId())).isNotNull();

        suspendSubject(sc.subjectId());

        assertThat(eventNode(board(w, "specialty", specialty), seeded.eventId())).isNull();
    }
}
