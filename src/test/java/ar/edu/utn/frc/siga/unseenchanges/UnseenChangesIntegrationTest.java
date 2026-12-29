package ar.edu.utn.frc.siga.unseenchanges;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ar.edu.utn.frc.siga.AbstractIntegrationTest;
import ar.edu.utn.frc.siga.allocation.model.Allocation;
import ar.edu.utn.frc.siga.allocation.model.AllocationSource;
import ar.edu.utn.frc.siga.allocation.repository.AllocationRepository;
import ar.edu.utn.frc.siga.auth.model.SystemRole;
import ar.edu.utn.frc.siga.auth.repository.RoleAssignmentRepository;
import ar.edu.utn.frc.siga.auth.repository.UserRepository;
import ar.edu.utn.frc.siga.common.security.ScopeType;
import ar.edu.utn.frc.siga.events.model.Occurrence;
import ar.edu.utn.frc.siga.events.repository.AcademicEventRepository;
import ar.edu.utn.frc.siga.events.repository.OccurrenceRepository;
import ar.edu.utn.frc.siga.space.model.Building;
import ar.edu.utn.frc.siga.testsupport.IntegrationTestData;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.temporal.TemporalAdjusters;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@Import(IntegrationTestData.class)
@DisplayName("Cambios sin ver de Asignaciones y Eventos (integración)")
class UnseenChangesIntegrationTest extends AbstractIntegrationTest {

    private static final String PATH = "/v1/unseen-changes";

    @Autowired
    private IntegrationTestData testData;
    @Autowired
    private AllocationRepository allocationRepository;
    @Autowired
    private OccurrenceRepository occurrenceRepository;
    @Autowired
    private AcademicEventRepository academicEventRepository;
    @Autowired
    private UserRepository userRepository;
    @Autowired
    private RoleAssignmentRepository roleAssignmentRepository;
    @Autowired
    private JdbcTemplate jdbcTemplate;
    @Autowired
    private ObjectMapper objectMapper;
    @Autowired
    private WebApplicationContext context;

    private record Counts(Integer allocations, Integer events) {
    }

    private record Viewer(String email, MockMvc client) {
    }

    @Test
    @DisplayName("ASIG-RN-10: un evento con varias fechas asignadas, cambiadas y liberadas cuenta una vez; uno nuevo sin aula solo cuenta en Eventos")
    void countsEachEventOnce() throws Exception {
        Building building = testData.edificio();
        List<Occurrence> event = event();
        Viewer viewer = reader();

        Allocation first = allocate(event.get(0), building);
        allocate(event.get(1), building);
        first.setClassroomId(testData.aula(building).getId());
        first = allocationRepository.save(first);
        allocationRepository.delete(first);
        assertThat(counts(viewer)).isEqualTo(new Counts(1, 1));

        event();
        assertThat(counts(viewer)).isEqualTo(new Counts(1, 2));
    }

    @Test
    @DisplayName("ASIG-RN-10: cada tipo de cambio de aula cuenta por separado, y editar solo la observación no es un cambio de aula")
    void countsAssignmentChangeAndRelease() throws Exception {
        Building building = testData.edificio();
        Allocation allocation = allocate(event().getFirst(), building);
        Viewer viewer = reader();
        assertThat(counts(viewer).allocations()).isZero();

        allocation.setObservation("con proyector");
        allocation = allocationRepository.save(allocation);
        assertThat(counts(viewer).allocations()).isZero();

        allocation.setClassroomId(testData.aula(building).getId());
        allocation = allocationRepository.save(allocation);
        assertThat(counts(viewer).allocations()).isEqualTo(1);

        markSeen(viewer, "ALLOCATIONS");
        allocationRepository.delete(allocation);
        assertThat(counts(viewer).allocations()).isEqualTo(1);
    }

    @Test
    @DisplayName("ASIG-RN-10: los cambios propios no cuentan y sí los del sistema")
    void ignoresOwnChanges() throws Exception {
        Building building = testData.edificio();
        List<Occurrence> event = event();
        Viewer other = reader();

        asFixtureUser(() -> {
            allocate(event.getFirst(), building);
        });
        assertThat(counts(other)).isEqualTo(new Counts(1, 1));

        Viewer fixture = new Viewer(null, mockMvc);
        markSeen(fixture, "ALLOCATIONS");
        markSeen(fixture, "EVENTS");
        asFixtureUser(() -> {
            allocate(event.get(1), building);
        });
        assertThat(counts(fixture)).isEqualTo(new Counts(0, 0));

        allocate(event.get(2), building);
        assertThat(counts(fixture)).isEqualTo(new Counts(1, 1));
    }

    @Test
    @DisplayName("ASIG-RN-10: el auxiliar cuenta lo que sale de su edificio o entra en él, y no lo ajeno")
    void scopesByOriginAndDestination() throws Exception {
        Building origin = testData.edificio();
        Building destination = testData.edificio();
        List<Occurrence> event = event();
        Allocation allocation = allocate(event.getFirst(), origin);
        Viewer atOrigin = auxiliaryOf(origin);
        Viewer atDestination = auxiliaryOf(destination);
        Viewer elsewhere = auxiliaryOf(testData.edificio());

        allocation.setClassroomId(testData.aula(destination).getId());
        allocation = allocationRepository.save(allocation);

        assertThat(counts(atOrigin)).isEqualTo(new Counts(1, 1));
        assertThat(counts(atDestination)).isEqualTo(new Counts(1, 1));
        assertThat(counts(elsewhere)).isEqualTo(new Counts(0, 0));

        markSeen(atDestination, "ALLOCATIONS");
        allocationRepository.delete(allocation);
        assertThat(counts(atDestination).allocations()).isEqualTo(1);
        assertThat(counts(elsewhere)).isEqualTo(new Counts(0, 0));
    }

    @Test
    @DisplayName("EVT-RN-05: modificar un evento o una de sus fechas cuenta en Eventos y no en Asignaciones; al auxiliar solo si el evento tiene aula en su edificio")
    void eventChangesCountOnlyInEvents() throws Exception {
        Building building = testData.edificio();
        List<Occurrence> withRoom = event();
        List<Occurrence> withoutRoom = event();
        allocate(withRoom.getFirst(), building);
        Viewer all = reader();
        Viewer auxiliary = auxiliaryOf(building);
        Viewer elsewhere = auxiliaryOf(testData.edificio());

        changeEnrolled(withRoom);
        changeEnrolled(withoutRoom);
        assertThat(counts(all)).isEqualTo(new Counts(0, 2));
        assertThat(counts(auxiliary)).isEqualTo(new Counts(0, 1));
        assertThat(counts(elsewhere)).isEqualTo(new Counts(0, 0));

        markSeen(all, "EVENTS");
        Occurrence moved = withRoom.getFirst();
        moved.setDate(moved.getDate().plusDays(1));
        occurrenceRepository.save(moved);
        assertThat(counts(all)).isEqualTo(new Counts(0, 1));
    }

    @Test
    @DisplayName("ASIG-RN-10: marcar una sección la deja en 0 sin tocar la otra, y lo posterior vuelve a contar")
    void markingSeenOnlyClearsThatSection() throws Exception {
        Building building = testData.edificio();
        List<Occurrence> event = event();
        Viewer viewer = reader();
        Viewer untouched = reader();
        allocate(event.get(0), building);

        markSeen(viewer, "ALLOCATIONS");
        assertThat(counts(viewer)).isEqualTo(new Counts(0, 1));
        assertThat(counts(untouched)).isEqualTo(new Counts(1, 1));

        markSeen(viewer, "EVENTS");
        assertThat(counts(viewer)).isEqualTo(new Counts(0, 0));

        allocate(event.get(1), building);
        assertThat(counts(viewer)).isEqualTo(new Counts(1, 1));
    }

    @Test
    @DisplayName("ASIG-RN-10: la marca nunca retrocede")
    void markNeverGoesBack() throws Exception {
        Viewer viewer = reader();
        markSeen(viewer, "ALLOCATIONS");
        jdbcTemplate.update("UPDATE seccion_vista SET id_ultima_revision = id_ultima_revision + 1000000 WHERE usuario = ?",
                viewer.email());
        Integer ahead = lastRevisionOf(viewer);

        markSeen(viewer, "ALLOCATIONS");

        assertThat(lastRevisionOf(viewer)).isEqualTo(ahead);
    }

    @Test
    @DisplayName("ASIG-RN-10: quien nunca entró arranca en el despliegue, no con el historial anterior")
    void neverVisitedStartsAtDeployment() throws Exception {
        Building building = testData.edificio();
        List<Occurrence> event = event();
        Viewer viewer = reader();
        allocate(event.get(0), building);
        assertThat(counts(viewer)).isEqualTo(new Counts(1, 1));

        Integer previous = jdbcTemplate.queryForObject("SELECT id_revision FROM seccion_vista_inicio", Integer.class);
        jdbcTemplate.update("UPDATE seccion_vista_inicio SET id_revision = (SELECT max(rev) FROM revinfo)");
        try {
            assertThat(counts(viewer)).isEqualTo(new Counts(0, 0));
            allocate(event.get(1), building);
            assertThat(counts(viewer)).isEqualTo(new Counts(1, 1));
        } finally {
            jdbcTemplate.update("UPDATE seccion_vista_inicio SET id_revision = ?", previous);
        }
    }

    @Test
    @DisplayName("ASIG-RN-10: el contador se detiene en 100")
    void stopsAtOneHundred() throws Exception {
        Viewer viewer = reader();
        Integer rev = jdbcTemplate.queryForObject("""
                INSERT INTO revinfo (fecha_revision, tipo_actor) VALUES (localtimestamp, 'SYSTEM') RETURNING rev
                """, Integer.class);
        jdbcTemplate.update("""
                WITH nuevos AS (
                    INSERT INTO evento_academico (id_evento_academico, cantidad_inscriptos, hora_inicio,
                                                  duracion_minutos, tipo_evento)
                    SELECT 700000000 + g, 10, '10:00', 60, 'RECURRING' FROM generate_series(1, 130) g
                    RETURNING id_evento_academico)
                INSERT INTO evento_academico_aud (id_evento_academico, rev, revtype, tipo_evento)
                SELECT id_evento_academico, ?, 0, 'RECURRING' FROM nuevos
                """, rev);
        try {
            assertThat(counts(viewer)).isEqualTo(new Counts(0, 100));
        } finally {
            jdbcTemplate.update("DELETE FROM evento_academico_aud WHERE rev = ?", rev);
            jdbcTemplate.update("DELETE FROM evento_academico WHERE id_evento_academico > 700000000");
        }
    }

    @Test
    @DisplayName("ASIG-RN-10: sin permiso para ver las pantallas da null y marcarlas responde 403; sin sesión, 401; sección inválida, 400")
    void requiresAccessToTheSection() throws Exception {
        Viewer viewer = reader();
        roleAssignmentRepository.deleteAll(roleAssignmentRepository.findAllByUserId(
                userRepository.findByEmailAndEnabledTrue(viewer.email()).orElseThrow().getId()));

        assertThat(counts(viewer)).isEqualTo(new Counts(null, null));
        postSeen(viewer, "ALLOCATIONS").andExpect(status().isForbidden());
        postSeen(viewer, "EVENTS").andExpect(status().isForbidden());
        assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM seccion_vista WHERE usuario = ?", Integer.class,
                viewer.email())).isZero();

        MockMvc anonymous = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        anonymous.perform(get(PATH)).andExpect(status().isUnauthorized());
        postSeen(new Viewer(null, mockMvc), "OTRA").andExpect(status().isBadRequest());
        mockMvc.perform(post(PATH + "/seen").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest());
    }

    private Viewer reader() {
        String email = "lector-" + System.nanoTime() + "@frc.utn.edu.ar";
        return new Viewer(email, mockMvcAs(email, SystemRole.CONSULTA));
    }

    private Viewer auxiliaryOf(Building building) {
        String email = "aux-" + System.nanoTime() + "@frc.utn.edu.ar";
        return new Viewer(email, mockMvcAsScoped(email, SystemRole.AUXILIAR_AULICO, ScopeType.BUILDING,
                building.getId()));
    }

    private List<Occurrence> event() {
        var academic = testData.materiaYComision();
        LocalDate start = LocalDate.now().plusYears(1).with(TemporalAdjusters.nextOrSame(DayOfWeek.TUESDAY));
        Long eventId = testData.eventoRecurrente(academic.subjectId(), academic.commissionId(), DayOfWeek.TUESDAY,
                LocalTime.of(10, 0), 90, start, start.plusWeeks(2), 30);
        return occurrenceRepository.findByEvent_Id(eventId);
    }

    private Allocation allocate(Occurrence occurrence, Building building) {
        return allocationRepository.save(Allocation.builder().occurrenceId(occurrence.getId())
                .classroomId(testData.aula(building).getId()).source(AllocationSource.MANUAL).build());
    }

    private void changeEnrolled(List<Occurrence> occurrences) {
        var event = academicEventRepository.findById(occurrences.getFirst().getEvent().getId()).orElseThrow();
        event.setEnrolled(event.getEnrolled() + 1);
        academicEventRepository.save(event);
    }

    private Integer lastRevisionOf(Viewer viewer) {
        return jdbcTemplate.queryForObject("SELECT id_ultima_revision FROM seccion_vista WHERE usuario = ?",
                Integer.class, viewer.email());
    }

    private Counts counts(Viewer viewer) throws Exception {
        JsonNode body = objectMapper.readTree(viewer.client().perform(get(PATH)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
        assertThat(body.propertyNames()).containsExactlyInAnyOrder("allocations", "events");
        return new Counts(value(body.get("allocations")), value(body.get("events")));
    }

    private static Integer value(JsonNode node) {
        return node.isNull() ? null : Integer.valueOf(node.asInt());
    }

    private void markSeen(Viewer viewer, String section) throws Exception {
        postSeen(viewer, section).andExpect(status().isNoContent());
    }

    private ResultActions postSeen(Viewer viewer, String section) throws Exception {
        return viewer.client().perform(post(PATH + "/seen").contentType(MediaType.APPLICATION_JSON)
                .content("{\"section\":\"" + section + "\"}"));
    }
}
