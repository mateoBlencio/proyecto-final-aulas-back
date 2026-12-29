package ar.edu.utn.frc.siga.occupancy;

import ar.edu.utn.frc.siga.AbstractIntegrationTest;
import ar.edu.utn.frc.siga.allocation.service.AllocationService;
import ar.edu.utn.frc.siga.allocation.service.command.AllocationCommand;
import ar.edu.utn.frc.siga.allocation.service.command.AllocationItem;
import ar.edu.utn.frc.siga.allocation.service.command.AllocationTarget;
import ar.edu.utn.frc.siga.allocation.service.command.DeallocationCommand;
import ar.edu.utn.frc.siga.cameracount.dto.response.CameraProbeResponseDto;
import ar.edu.utn.frc.siga.cameracount.service.CameraCountService;
import ar.edu.utn.frc.siga.events.dto.request.CreateUniqueEventRequestDto;
import ar.edu.utn.frc.siga.events.model.Occurrence;
import ar.edu.utn.frc.siga.events.model.UniqueEventKind;
import ar.edu.utn.frc.siga.events.repository.OccurrenceRepository;
import ar.edu.utn.frc.siga.events.service.AcademicEventService;
import ar.edu.utn.frc.siga.events.service.OccurrenceService;
import ar.edu.utn.frc.siga.occupancy.model.ClassroomCamera;
import ar.edu.utn.frc.siga.occupancy.repository.ClassroomCameraRepository;
import ar.edu.utn.frc.siga.occupancy.service.MeasurementPlanningService;
import ar.edu.utn.frc.siga.space.model.Building;
import ar.edu.utn.frc.siga.space.model.Classroom;
import ar.edu.utn.frc.siga.testsupport.IntegrationTestData;
import ar.edu.utn.frc.siga.testsupport.IntegrationTestData.SubjectAndCommission;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doReturn;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Sin {@code @Transactional}: la planificación toma un advisory lock y los datos tienen que estar commiteados.
 * Todas las aserciones filtran por ocurrencia o aula propias, porque el Postgres es compartido con otras clases.
 */
@Import(IntegrationTestData.class)
@DisplayName("Planificación de mediciones de cámara (integración)")
class MeasurementPlanningIntegrationTest extends AbstractIntegrationTest {

    private static final ZoneId ZONE = ZoneId.of("America/Argentina/Buenos_Aires");
    private static final LocalTime START = LocalTime.of(8, 0);
    private static final String MARGIN_KEY = "occupancy.measurement.marginMinutes";
    private static final String CAMERA = "/v1/classrooms/{id}/camera";

    @MockitoBean
    private CameraCountService cameraCountService;

    @Autowired
    private IntegrationTestData testData;
    @Autowired
    private MeasurementPlanningService planningService;
    @Autowired
    private AllocationService allocationService;
    @Autowired
    private AcademicEventService academicEventService;
    @Autowired
    private OccurrenceService occurrenceService;
    @Autowired
    private OccurrenceRepository occurrenceRepository;
    @Autowired
    private ClassroomCameraRepository cameraRepository;
    @Autowired
    private JdbcTemplate jdbcTemplate;

    private Building building;
    private SubjectAndCommission academic;
    private LocalDate date;

    private record Row(long id, long classroomId, int segment, int segmentCount, String status, Instant scheduledAt,
                       Instant windowStart, long classOccurrenceId) {
    }

    @BeforeEach
    void setUp() {
        building = testData.edificio();
        academic = testData.materiaYComision();
        date = LocalDate.now(ZONE).plusDays(3);
        doReturn(new CameraProbeResponseDto(true, 1920, 1080, null, 100L))
                .when(cameraCountService).probe(anyString());
    }

    @AfterEach
    void restoreMargin() throws Exception {
        mockMvc.perform(put("/v1/settings/{key}", MARGIN_KEY).contentType(MediaType.APPLICATION_JSON)
                .content("{\"value\":\"20\"}")).andExpect(status().isOk());
    }

    private Classroom classroomWithCamera() {
        Classroom classroom = testData.aula(building);
        cameraRepository.saveAndFlush(ClassroomCamera.builder().classroomId(classroom.getId())
                .encryptedUrl("v1:integracion").maskedUrl("rtsp://***@integracion/...").connectionVerified(true)
                .urlUpdatedAt(Instant.now()).build());
        return classroom;
    }

    private Occurrence classAt(LocalTime start, int minutes) {
        Long eventId = testData.eventoRecurrente(academic.subjectId(), academic.commissionId(), date.getDayOfWeek(),
                start, minutes, date, date, 30);
        return occurrenceRepository.findByEvent_Id(eventId).getFirst();
    }

    private Instant startOf(LocalTime start) {
        return date.atTime(start).atZone(ZONE).toInstant();
    }

    private void allocate(Long occurrenceId, Classroom classroom) {
        asFixtureUser(() -> {
            allocationService.allocate(AllocationCommand.manual(List.of(new AllocationItem(
                    new AllocationTarget.Occurrences(List.of(occurrenceId)), classroom.getId())), "prueba"));
        });
    }

    private void reallocate(Long occurrenceId, Classroom classroom) {
        asFixtureUser(() -> {
            allocationService.reallocate(AllocationCommand.manual(List.of(new AllocationItem(
                    new AllocationTarget.Occurrences(List.of(occurrenceId)), classroom.getId())), "prueba"));
        });
    }

    private void deallocate(Long occurrenceId) {
        asFixtureUser(() -> {
            allocationService.deallocate(new DeallocationCommand(
                    List.of(new AllocationTarget.Occurrences(List.of(occurrenceId))), "prueba"));
        });
    }

    private List<Row> rowsOfOccurrence(Long occurrenceId) {
        return jdbcTemplate.query("""
                SELECT id_medicion, id_aula, tramo, cantidad_tramos, estado, programada_para, ventana_inicio,
                       id_ocurrencia_clase
                FROM medicion_camara WHERE id_ocurrencia = ? ORDER BY id_medicion
                """, (rs, i) -> new Row(rs.getLong("id_medicion"), rs.getLong("id_aula"), rs.getInt("tramo"),
                rs.getInt("cantidad_tramos"), rs.getString("estado"),
                rs.getObject("programada_para", OffsetDateTime.class).toInstant(),
                rs.getObject("ventana_inicio", OffsetDateTime.class).toInstant(),
                rs.getLong("id_ocurrencia_clase")), occurrenceId);
    }

    private List<Row> pending(Long occurrenceId) {
        return rowsOfOccurrence(occurrenceId).stream().filter(r -> r.status().equals("PENDING")).toList();
    }

    private List<Row> discarded(Long occurrenceId) {
        return rowsOfOccurrence(occurrenceId).stream().filter(r -> r.status().equals("DISCARDED")).toList();
    }

    private int pendingInClassroom(Long classroomId) {
        return jdbcTemplate.queryForObject(
                "SELECT count(*) FROM medicion_camara WHERE id_aula = ? AND estado = 'PENDING'", Integer.class,
                classroomId);
    }

    @Test
    @DisplayName("1: clase de 120 min en un aula con cámara crea 2 filas PENDING con el minuto sorteado en cada tramo")
    void twoHourClassCreatesTwoRowsInsideTheirSegments() {
        Classroom a = classroomWithCamera();
        Occurrence occurrence = classAt(START, 120);
        allocate(occurrence.getId(), a);

        planningService.planHorizon();

        Instant start = startOf(START);
        List<Row> rows = pending(occurrence.getId());
        assertThat(rows).hasSize(2);
        assertThat(rows).extracting(Row::segmentCount).containsOnly(2);
        assertThat(rows).extracting(Row::classroomId).containsOnly(a.getId());
        assertThat(rows).extracting(Row::classOccurrenceId).containsOnly(occurrence.getId());
        assertThat(rows).extracting(Row::windowStart).containsOnly(start.plus(20, ChronoUnit.MINUTES));
        Row first = rows.stream().filter(r -> r.segment() == 1).findFirst().orElseThrow();
        Row second = rows.stream().filter(r -> r.segment() == 2).findFirst().orElseThrow();
        assertThat(first.scheduledAt()).isBetween(start.plus(20, ChronoUnit.MINUTES),
                start.plus(59, ChronoUnit.MINUTES));
        assertThat(second.scheduledAt()).isBetween(start.plus(60, ChronoUnit.MINUTES),
                start.plus(99, ChronoUnit.MINUTES));
        List<Instant> segmentEnds = jdbcTemplate.query(
                "SELECT fin_tramo FROM medicion_camara WHERE id_ocurrencia = ? AND estado = 'PENDING' ORDER BY tramo",
                (rs, i) -> rs.getObject("fin_tramo", OffsetDateTime.class).toInstant(), occurrence.getId());
        assertThat(segmentEnds).containsExactly(start.plus(60, ChronoUnit.MINUTES),
                start.plus(100, ChronoUnit.MINUTES));
    }

    @Test
    @DisplayName("2: una segunda pasada sin cambios conserva los mismos id_medicion y programada_para")
    void secondPassKeepsTheSameRows() {
        Classroom a = classroomWithCamera();
        Occurrence occurrence = classAt(START, 120);
        allocate(occurrence.getId(), a);
        planningService.planHorizon();
        List<Row> before = pending(occurrence.getId());

        planningService.planHorizon();

        assertThat(pending(occurrence.getId())).containsExactlyInAnyOrderElementsOf(before);
        assertThat(rowsOfOccurrence(occurrence.getId())).hasSize(2);
    }

    @Test
    @DisplayName("3: reasignada a otra aula con cámara, las del aula vieja quedan DISCARDED y hay 2 PENDING en la nueva")
    void reassignedToAnotherCameraClassroomMovesTheRows() {
        Classroom a = classroomWithCamera();
        Classroom b = classroomWithCamera();
        Occurrence occurrence = classAt(START, 120);
        allocate(occurrence.getId(), a);
        planningService.planHorizon();

        reallocate(occurrence.getId(), b);
        planningService.planHorizon();

        assertThat(discarded(occurrence.getId())).hasSize(2).extracting(Row::classroomId).containsOnly(a.getId());
        assertThat(pending(occurrence.getId())).hasSize(2).extracting(Row::classroomId).containsOnly(b.getId());
    }

    @Test
    @DisplayName("4: reasignada a un aula sin cámara, las del aula anterior quedan DISCARDED y no queda ninguna PENDING")
    void reassignedToClassroomWithoutCameraLeavesNothingPending() {
        Classroom a = classroomWithCamera();
        Classroom c = testData.aula(building);
        Occurrence occurrence = classAt(START, 120);
        allocate(occurrence.getId(), a);
        planningService.planHorizon();

        reallocate(occurrence.getId(), c);
        planningService.planHorizon();

        assertThat(pending(occurrence.getId())).isEmpty();
        assertThat(discarded(occurrence.getId())).hasSize(2);
    }

    @Test
    @DisplayName("5: desasignada, no queda ninguna PENDING para la ocurrencia")
    void deallocatedLeavesNothingPending() {
        Classroom a = classroomWithCamera();
        Occurrence occurrence = classAt(START, 120);
        allocate(occurrence.getId(), a);
        planningService.planHorizon();
        assertThat(pending(occurrence.getId())).hasSize(2);

        deallocate(occurrence.getId());
        planningService.planHorizon();

        assertThat(pending(occurrence.getId())).isEmpty();
        assertThat(discarded(occurrence.getId())).hasSize(2);
    }

    @Test
    @DisplayName("6: DELETE de la cámara descarta las PENDING del aula sin correr el job")
    void deletingTheCameraDiscardsItsRowsImmediately() throws Exception {
        Classroom a = classroomWithCamera();
        Occurrence occurrence = classAt(START, 120);
        allocate(occurrence.getId(), a);
        planningService.planHorizon();
        assertThat(pendingInClassroom(a.getId())).isEqualTo(2);

        mockMvc.perform(delete(CAMERA, a.getId()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"currentPassword\":\"integration-test-fixture-password\"}")).andExpect(status().isNoContent());

        assertThat(pendingInClassroom(a.getId())).isZero();
        assertThat(discarded(occurrence.getId())).hasSize(2);
    }

    @Test
    @DisplayName("7: POST de la cámara planifica en el acto una ocurrencia futura ya asignada al aula")
    void addingTheCameraPlansTheClassroomImmediately() throws Exception {
        Classroom a = testData.aula(building);
        Occurrence occurrence = classAt(START, 120);
        allocate(occurrence.getId(), a);
        assertThat(rowsOfOccurrence(occurrence.getId())).isEmpty();

        mockMvc.perform(post(CAMERA, a.getId()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"rtspUrl\":\"rtsp://u:p@172.16.1.10:554/Streaming/Channels/101\",\"currentPassword\":\"integration-test-fixture-password\"}"))
                .andExpect(status().isCreated());

        assertThat(pending(occurrence.getId())).hasSize(2).extracting(Row::classroomId).containsOnly(a.getId());
    }

    @Test
    @DisplayName("8: espejo con la principal en A y el espejo en B crea filas en las dos aulas con id_ocurrencia_clase = principal")
    void mirrorGetsRowsInEachClassroomSharingTheClassOccurrence() {
        Classroom a = classroomWithCamera();
        Classroom b = classroomWithCamera();
        Occurrence principal = classAt(START, 120);
        Long mirrorId = occurrenceService.createSimultaneous(principal.getId(), 1).getFirst();
        allocate(principal.getId(), a);
        allocate(mirrorId, b);

        planningService.planHorizon();

        assertThat(pending(principal.getId())).hasSize(2).extracting(Row::classroomId).containsOnly(a.getId());
        assertThat(pending(mirrorId)).hasSize(2).extracting(Row::classroomId).containsOnly(b.getId());
        assertThat(pending(principal.getId())).extracting(Row::classOccurrenceId).containsOnly(principal.getId());
        assertThat(pending(mirrorId)).extracting(Row::classOccurrenceId).containsOnly(principal.getId());
    }

    @Test
    @DisplayName("9: clase de 40 min crea una sola fila a inicio + 20")
    void fortyMinuteClassIsMeasuredOnceInTheMiddle() {
        Classroom a = classroomWithCamera();
        Occurrence occurrence = classAt(START, 40);
        allocate(occurrence.getId(), a);

        planningService.planHorizon();

        List<Row> rows = pending(occurrence.getId());
        assertThat(rows).hasSize(1);
        assertThat(rows.getFirst().segmentCount()).isEqualTo(1);
        assertThat(rows.getFirst().scheduledAt()).isEqualTo(startOf(START).plus(20, ChronoUnit.MINUTES));
    }

    @Test
    @DisplayName("10: subir el margen a 30 por la API de settings re-planifica: ventana desde inicio + 30 y las de margen 20 DISCARDED")
    void changingTheMarginReplansTheRows() throws Exception {
        Classroom a = classroomWithCamera();
        Occurrence occurrence = classAt(START, 120);
        allocate(occurrence.getId(), a);
        planningService.planHorizon();
        assertThat(pending(occurrence.getId())).extracting(Row::windowStart)
                .containsOnly(startOf(START).plus(20, ChronoUnit.MINUTES));

        mockMvc.perform(put("/v1/settings/{key}", MARGIN_KEY).contentType(MediaType.APPLICATION_JSON)
                .content("{\"value\":\"30\"}")).andExpect(status().isOk());
        planningService.planHorizon();

        assertThat(pending(occurrence.getId())).hasSize(2)
                .extracting(Row::windowStart).containsOnly(startOf(START).plus(30, ChronoUnit.MINUTES));
        assertThat(discarded(occurrence.getId())).hasSize(2)
                .extracting(Row::windowStart).containsOnly(startOf(START).plus(20, ChronoUnit.MINUTES));
    }

    @Test
    @DisplayName("11: un evento único asignado a un aula con cámara también se mide, por el job y por el alta de cámara")
    void uniqueEventsAreMeasuredToo() throws Exception {
        Classroom viaJob = classroomWithCamera();
        Classroom viaAdd = testData.aula(building);
        Occurrence uniqueJob = uniqueAt(LocalTime.of(14, 0));
        allocate(uniqueJob.getId(), viaJob);
        Occurrence uniqueAdd = uniqueAt(LocalTime.of(16, 0));
        allocate(uniqueAdd.getId(), viaAdd);

        planningService.planHorizon();
        assertThat(pending(uniqueJob.getId())).isNotEmpty().extracting(Row::classroomId).containsOnly(viaJob.getId());
        assertThat(rowsOfOccurrence(uniqueAdd.getId())).isEmpty();
        mockMvc.perform(post(CAMERA, viaAdd.getId()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"rtspUrl\":\"rtsp://u:p@172.16.1.10:554/Streaming/Channels/101\",\"currentPassword\":\"integration-test-fixture-password\"}"))
                .andExpect(status().isCreated());

        assertThat(pending(uniqueAdd.getId())).isNotEmpty().extracting(Row::classroomId).containsOnly(viaAdd.getId());
    }

    @Test
    @DisplayName("12: si la comisión del evento se da de baja (clase suspendida), sus filas quedan DISCARDED")
    void suspendedClassRowsAreDiscarded() {
        Classroom a = classroomWithCamera();
        Occurrence occurrence = classAt(START, 120);
        allocate(occurrence.getId(), a);
        planningService.planHorizon();
        assertThat(pending(occurrence.getId())).hasSize(2);

        jdbcTemplate.update("UPDATE comision SET eliminado_en = now() WHERE id_comision = ?",
                academic.commissionId());
        planningService.planHorizon();

        assertThat(pending(occurrence.getId())).isEmpty();
        assertThat(discarded(occurrence.getId())).hasSize(2);
    }

    private Occurrence uniqueAt(LocalTime start) {
        Long eventId = academicEventService.createUniqueEvent(new CreateUniqueEventRequestDto(
                UniqueEventKind.EXAMEN_FINAL, academic.subjectId(), academic.commissionId(), date, start, 60, 20,
                null, null, null, null, null, null)).id();
        return occurrenceRepository.findByEvent_Id(eventId).getFirst();
    }
}
