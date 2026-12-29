package ar.edu.utn.frc.siga.occupancy;

import ar.edu.utn.frc.siga.AbstractIntegrationTest;
import ar.edu.utn.frc.siga.allocation.service.AllocationService;
import ar.edu.utn.frc.siga.allocation.service.command.AllocationCommand;
import ar.edu.utn.frc.siga.allocation.service.command.AllocationItem;
import ar.edu.utn.frc.siga.allocation.service.command.AllocationTarget;
import ar.edu.utn.frc.siga.cameracount.dto.response.CameraCountResponseDto;
import ar.edu.utn.frc.siga.cameracount.dto.response.CameraProbeResponseDto;
import ar.edu.utn.frc.siga.cameracount.exception.CameraCountUnavailableException;
import ar.edu.utn.frc.siga.cameracount.model.CameraCountStatus;
import ar.edu.utn.frc.siga.cameracount.service.CameraCountService;
import ar.edu.utn.frc.siga.events.model.Occurrence;
import ar.edu.utn.frc.siga.events.repository.OccurrenceRepository;
import ar.edu.utn.frc.siga.occupancy.service.MeasurementPlanningService;
import ar.edu.utn.frc.siga.occupancy.service.impl.MeasurementWorker;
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
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Sin {@code @Transactional}: el worker commitea en cada paso. El Postgres es compartido, así que cada test
 * descarta las filas pendientes ajenas antes de empezar y borra las suyas al terminar.
 */
@Import(IntegrationTestData.class)
@DisplayName("Worker de mediciones de cámara (integración)")
class MeasurementWorkerIntegrationTest extends AbstractIntegrationTest {

    private static final ZoneId ZONE = ZoneId.of("America/Argentina/Buenos_Aires");
    private static final LocalTime START = LocalTime.of(8, 0);
    private static final String CAMERA = "/v1/classrooms/{id}/camera";
    private static final String RTSP = "rtsp://u:p@172.16.1.10:554/Streaming/Channels/101";

    @MockitoBean
    private CameraCountService cameraCountService;

    @Autowired
    private IntegrationTestData testData;
    @Autowired
    private MeasurementWorker worker;
    @Autowired
    private MeasurementPlanningService planningService;
    @Autowired
    private AllocationService allocationService;
    @Autowired
    private OccurrenceRepository occurrenceRepository;
    @Autowired
    private JdbcTemplate jdbcTemplate;

    private Building building;
    private SubjectAndCommission academic;
    private LocalDate date;
    private final List<Long> classroomIds = new ArrayList<>();

    @BeforeEach
    void setUp() {
        building = testData.edificio();
        academic = testData.materiaYComision();
        date = LocalDate.now(ZONE).plusDays(3);
        jdbcTemplate.update("UPDATE medicion_camara SET estado = 'DISCARDED' WHERE estado IN ('PENDING', 'IN_PROGRESS')");
        worker.resume();
        doReturn(new CameraProbeResponseDto(true, 1920, 1080, null, 100L))
                .when(cameraCountService).probe(anyString());
    }

    @AfterEach
    void cleanUp() {
        classroomIds.forEach(id -> jdbcTemplate.update("DELETE FROM medicion_camara WHERE id_aula = ?", id));
    }

    private Classroom classroomWithCamera() throws Exception {
        Classroom classroom = testData.aula(building);
        classroomIds.add(classroom.getId());
        mockMvc.perform(post(CAMERA, classroom.getId()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"rtspUrl\":\"" + RTSP + "\",\"currentPassword\":\"integration-test-fixture-password\"}")).andExpect(status().isCreated());
        return classroom;
    }

    private Occurrence allocatedClass(Classroom classroom) {
        Long eventId = testData.eventoRecurrente(academic.subjectId(), academic.commissionId(),
                date.getDayOfWeek(), START, 120, date, date, 30);
        Occurrence occurrence = occurrenceRepository.findByEvent_Id(eventId).getFirst();
        allocate(occurrence.getId(), classroom);
        return occurrence;
    }

    private void allocate(Long occurrenceId, Classroom classroom) {
        asFixtureUser(() -> allocationService.allocate(AllocationCommand.manual(List.of(new AllocationItem(
                new AllocationTarget.Occurrences(List.of(occurrenceId)), classroom.getId())), "prueba")));
    }

    private void reallocate(Long occurrenceId, Classroom classroom) {
        asFixtureUser(() -> allocationService.reallocate(AllocationCommand.manual(List.of(new AllocationItem(
                new AllocationTarget.Occurrences(List.of(occurrenceId)), classroom.getId())), "prueba")));
    }

    private OffsetDateTime classStart() {
        return date.atTime(START).atZone(ZONE).toOffsetDateTime();
    }

    private long insert(Occurrence occurrence, Classroom classroom, int segment, String status,
                        int scheduledOffsetMinutes, int segmentEndOffsetMinutes, Integer takenOffsetMinutes) {
        return jdbcTemplate.queryForObject("""
                INSERT INTO medicion_camara (id_ocurrencia, id_ocurrencia_clase, id_aula, tramo, cantidad_tramos,
                    ventana_inicio, ventana_fin, programada_para, fin_tramo, estado, tomada_en, creado_en, actualizado_en)
                VALUES (?, ?, ?, ?, 2, ?, ?, now() + make_interval(mins => ?), now() + make_interval(mins => ?), ?,
                    CASE WHEN ?::int IS NULL THEN NULL ELSE now() + make_interval(mins => ?::int) END,
                    now() AT TIME ZONE 'UTC', now() AT TIME ZONE 'UTC')
                RETURNING id_medicion
                """, Long.class, occurrence.getId(), occurrence.getId(), classroom.getId(), segment,
                classStart().plusMinutes(20), classStart().plusMinutes(100), scheduledOffsetMinutes,
                segmentEndOffsetMinutes, status, takenOffsetMinutes, takenOffsetMinutes);
    }

    private long dueRow(Occurrence occurrence, Classroom classroom, int segment) {
        return insert(occurrence, classroom, segment, "PENDING", -1, 20, null);
    }

    private Map<String, Object> row(long id) {
        return jdbcTemplate.queryForMap("SELECT * FROM medicion_camara WHERE id_medicion = ?", id);
    }

    private static CameraCountResponseDto ok(int people) {
        return new CameraCountResponseDto(CameraCountStatus.OK, people, people + 0.6, 5, 4,
                Instant.parse("2026-12-28T12:00:00Z"), 24000, "yolo-test");
    }

    private static CameraCountResponseDto noSignal() {
        return new CameraCountResponseDto(CameraCountStatus.NO_SIGNAL, null, null, 5, 0,
                Instant.parse("2026-12-28T12:00:00Z"), 1000, null);
    }

    private static Instant instant(Object timestamptz) {
        return ((java.sql.Timestamp) timestamptz).toInstant();
    }

    @Test
    @DisplayName("1: conteo OK deja MEASURED con cantidad, estimado, muestras, modelo y hora; llama con la URL descifrada y el id")
    void okCountIsStored() throws Exception {
        Classroom a = classroomWithCamera();
        long id = dueRow(allocatedClass(a), a, 1);
        when(cameraCountService.count(anyString(), anyInt(), anyString())).thenReturn(ok(12));

        worker.runCycle();

        Map<String, Object> row = row(id);
        assertThat(row.get("estado")).isEqualTo("MEASURED");
        assertThat(row.get("cantidad")).isEqualTo(12);
        assertThat((Double) row.get("estimado")).isEqualTo(12.6);
        assertThat(((Number) row.get("muestras_ok")).intValue()).isEqualTo(4);
        assertThat(row.get("modelo")).isEqualTo("yolo-test");
        assertThat(instant(row.get("medido_en"))).isEqualTo(Instant.parse("2026-12-28T12:00:00Z"));
        verify(cameraCountService).count(RTSP, 5, String.valueOf(id));
    }

    @Test
    @DisplayName("2: sin señal con el tramo abierto queda PENDING, un intento, reprogramada 5 minutos después y con el motivo")
    void noSignalIsRescheduledInsideTheSegment() throws Exception {
        Classroom a = classroomWithCamera();
        long id = dueRow(allocatedClass(a), a, 1);
        when(cameraCountService.count(anyString(), anyInt(), anyString())).thenReturn(noSignal());
        Instant before = Instant.now();

        worker.runCycle();

        Map<String, Object> row = row(id);
        assertThat(row.get("estado")).isEqualTo("PENDING");
        assertThat(((Number) row.get("intentos")).intValue()).isEqualTo(1);
        assertThat(row.get("motivo_fallo")).isEqualTo("NO_SIGNAL");
        assertThat(row.get("tomada_en")).isNull();
        assertThat(instant(row.get("programada_para")))
                .isBetween(before.plus(5, ChronoUnit.MINUTES), Instant.now().plus(5, ChronoUnit.MINUTES));
        verify(cameraCountService, times(1)).count(anyString(), anyInt(), anyString());
    }

    @Test
    @DisplayName("3: sin señal cuando el reintento caería después del cierre del tramo queda LOST con NO_SIGNAL")
    void noSignalWithTheSegmentAboutToCloseIsLost() throws Exception {
        Classroom a = classroomWithCamera();
        long id = insert(allocatedClass(a), a, 1, "PENDING", -1, 3, null);
        when(cameraCountService.count(anyString(), anyInt(), anyString())).thenReturn(noSignal());

        worker.runCycle();

        Map<String, Object> row = row(id);
        assertThat(row.get("estado")).isEqualTo("LOST");
        assertThat(row.get("motivo_fallo")).isEqualTo("NO_SIGNAL");
        assertThat(((Number) row.get("intentos")).intValue()).isEqualTo(1);
    }

    @Test
    @DisplayName("4: servicio no disponible devuelve la fila a PENDING sin gastar intento, pausa y no toma la segunda")
    void unavailableServiceReleasesAndPauses() throws Exception {
        Classroom a = classroomWithCamera();
        Occurrence occurrence = allocatedClass(a);
        long first = dueRow(occurrence, a, 1);
        long second = insert(occurrence, a, 2, "PENDING", 0, 20, null);
        when(cameraCountService.count(anyString(), anyInt(), anyString()))
                .thenThrow(new CameraCountUnavailableException("saturado"));

        worker.runCycle();

        Map<String, Object> row = row(first);
        assertThat(row.get("estado")).isEqualTo("PENDING");
        assertThat(((Number) row.get("intentos")).intValue()).isZero();
        assertThat(row.get("tomada_en")).isNull();
        assertThat(row(second).get("estado")).isEqualTo("PENDING");
        verify(cameraCountService, times(1)).count(anyString(), anyInt(), anyString());
    }

    @Test
    @DisplayName("4b: una cámara que siempre da 503 frena un ciclo; en el siguiente se reprograma y la otra aula se mide")
    void slowCameraDoesNotBlockTheOthers() throws Exception {
        Classroom slowRoom = classroomWithCamera();
        Classroom okRoom = classroomWithCamera();
        long slow = dueRow(allocatedClass(slowRoom), slowRoom, 1);
        long other = insert(allocatedClass(okRoom), okRoom, 1, "PENDING", 0, 20, null);
        when(cameraCountService.count(anyString(), anyInt(), eq(String.valueOf(slow))))
                .thenThrow(new CameraCountUnavailableException("saturado"));
        when(cameraCountService.count(anyString(), anyInt(), eq(String.valueOf(other)))).thenReturn(ok(4));

        worker.runCycle();
        assertThat(row(other).get("estado")).isEqualTo("PENDING");
        worker.resume();
        worker.runCycle();

        assertThat(row(other).get("estado")).isEqualTo("MEASURED");
        Map<String, Object> row = row(slow);
        assertThat(row.get("estado")).isEqualTo("PENDING");
        assertThat(row.get("motivo_fallo")).isEqualTo("SERVICE_UNAVAILABLE");
        assertThat(((Number) row.get("intentos")).intValue()).isEqualTo(1);
        assertThat(instant(row.get("programada_para"))).isAfter(Instant.now().plus(4, ChronoUnit.MINUTES));
    }

    @Test
    @DisplayName("5: una pendiente con el tramo cerrado queda LOST con EXPIRED sin llamar al servicio; si ya había fallado conserva su motivo")
    void closedSegmentsAreLostWithoutCalling() throws Exception {
        Classroom a = classroomWithCamera();
        Occurrence occurrence = allocatedClass(a);
        long fresh = insert(occurrence, a, 1, "PENDING", -30, -1, null);
        long retried = insert(occurrence, a, 2, "PENDING", -30, -1, null);
        jdbcTemplate.update("UPDATE medicion_camara SET motivo_fallo = 'NO_SIGNAL', intentos = 3 WHERE id_medicion = ?",
                retried);

        worker.runCycle();

        assertThat(row(fresh).get("estado")).isEqualTo("LOST");
        assertThat(row(fresh).get("motivo_fallo")).isEqualTo("EXPIRED");
        assertThat(row(retried).get("estado")).isEqualTo("LOST");
        assertThat(row(retried).get("motivo_fallo")).isEqualTo("NO_SIGNAL");
        verify(cameraCountService, never()).count(anyString(), anyInt(), anyString());
    }

    @Test
    @DisplayName("6: una toma vencida (hace 6 min) se mide en el mismo ciclo con un intento; una de hace 1 min no se toca")
    void expiredLeaseIsRetakenAndFreshLeaseIsLeftAlone() throws Exception {
        Classroom a = classroomWithCamera();
        Occurrence occurrence = allocatedClass(a);
        long stale = insert(occurrence, a, 1, "IN_PROGRESS", -10, 20, -6);
        long fresh = insert(occurrence, a, 2, "IN_PROGRESS", -10, 20, -1);
        when(cameraCountService.count(anyString(), anyInt(), anyString())).thenReturn(ok(4));

        worker.runCycle();

        assertThat(row(stale).get("estado")).isEqualTo("MEASURED");
        assertThat(((Number) row(stale).get("intentos")).intValue()).isEqualTo(1);
        assertThat(row(fresh).get("estado")).isEqualTo("IN_PROGRESS");
        verify(cameraCountService, times(1)).count(anyString(), anyInt(), anyString());
    }

    @Test
    @DisplayName("7: si la ocurrencia se reasigna a otra aula durante la llamada, el resultado se descarta")
    void reallocationDuringTheCallDiscardsTheResult() throws Exception {
        Classroom a = classroomWithCamera();
        Classroom b = classroomWithCamera();
        Occurrence occurrence = allocatedClass(a);
        long id = dueRow(occurrence, a, 1);
        when(cameraCountService.count(anyString(), anyInt(), anyString())).thenAnswer(invocation -> {
            reallocate(occurrence.getId(), b);
            return ok(9);
        });

        worker.runCycle();

        assertThat(row(id).get("estado")).isEqualTo("DISCARDED");
        assertThat(row(id).get("cantidad")).isNull();
    }

    @Test
    @DisplayName("8: si la cámara se elimina durante la llamada, el resultado se descarta")
    void cameraDeletedDuringTheCallDiscardsTheResult() throws Exception {
        Classroom a = classroomWithCamera();
        long id = dueRow(allocatedClass(a), a, 1);
        when(cameraCountService.count(anyString(), anyInt(), anyString())).thenAnswer(invocation -> {
            mockMvc.perform(delete(CAMERA, a.getId()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"currentPassword\":\"integration-test-fixture-password\"}")).andExpect(status().isNoContent());
            return ok(9);
        });

        worker.runCycle();

        assertThat(row(id).get("estado")).isEqualTo("DISCARDED");
        assertThat(row(id).get("cantidad")).isNull();
    }

    @Test
    @DisplayName("9: con un tramo ya medido, la planificación no lo vuelve a crear ni choca con el índice")
    void planningDoesNotRecreateAMeasuredSegment() throws Exception {
        Classroom a = classroomWithCamera();
        Occurrence occurrence = allocatedClass(a);
        long measured = insert(occurrence, a, 1, "MEASURED", -30, 20, null);

        planningService.planHorizon();

        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                "SELECT id_medicion, tramo, estado FROM medicion_camara WHERE id_ocurrencia = ? ORDER BY tramo",
                occurrence.getId());
        assertThat(rows).hasSize(2);
        assertThat(rows.get(0).get("id_medicion")).isEqualTo(measured);
        assertThat(rows.get(0).get("estado")).isEqualTo("MEASURED");
        assertThat(rows.get(1).get("tramo")).isEqualTo(2);
        assertThat(rows.get(1).get("estado")).isEqualTo("PENDING");
    }

    @Test
    @DisplayName("10: el índice no admite dos filas no descartadas en el mismo tramo, pero sí si la existente está DISCARDED")
    void uniqueIndexCoversEveryNonDiscardedRow() throws Exception {
        Classroom a = classroomWithCamera();
        Occurrence occurrence = allocatedClass(a);
        long measured = insert(occurrence, a, 1, "MEASURED", -30, 20, null);

        assertThatThrownBy(() -> insert(occurrence, a, 1, "PENDING", 5, 20, null))
                .isInstanceOf(DataIntegrityViolationException.class);

        jdbcTemplate.update("UPDATE medicion_camara SET estado = 'DISCARDED' WHERE id_medicion = ?", measured);
        long replacement = insert(occurrence, a, 1, "PENDING", 5, 20, null);
        assertThat(row(replacement).get("estado")).isEqualTo("PENDING");
    }

    @Test
    @DisplayName("11: dos ciclos simultáneos con una sola fila vencida la miden una sola vez")
    void concurrentCyclesTakeTheRowOnlyOnce() throws Exception {
        Classroom a = classroomWithCamera();
        long id = dueRow(allocatedClass(a), a, 1);
        CountDownLatch inCall = new CountDownLatch(1);
        when(cameraCountService.count(anyString(), anyInt(), anyString())).thenAnswer(invocation -> {
            inCall.countDown();
            Thread.sleep(500);
            return ok(7);
        });
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            Future<?> first = executor.submit(worker::runCycle);
            assertThat(inCall.await(10, TimeUnit.SECONDS)).isTrue();
            Future<?> second = executor.submit(worker::runCycle);
            first.get(30, TimeUnit.SECONDS);
            second.get(30, TimeUnit.SECONDS);
        } finally {
            executor.shutdownNow();
        }

        verify(cameraCountService, times(1)).count(anyString(), anyInt(), anyString());
        assertThat(row(id).get("estado")).isEqualTo("MEASURED");
    }

    @Test
    @DisplayName("12: toma primero la fila con programada_para más vieja")
    void oldestScheduledRowIsTakenFirst() throws Exception {
        Classroom a = classroomWithCamera();
        Occurrence occurrence = allocatedClass(a);
        long newer = insert(occurrence, a, 1, "PENDING", -2, 20, null);
        long older = insert(occurrence, a, 2, "PENDING", -9, 20, null);
        List<String> calls = new ArrayList<>();
        when(cameraCountService.count(anyString(), anyInt(), anyString())).thenAnswer(invocation -> {
            calls.add(invocation.getArgument(2));
            return ok(1);
        });

        worker.runCycle();

        assertThat(calls).containsExactly(String.valueOf(older), String.valueOf(newer));
    }
}
