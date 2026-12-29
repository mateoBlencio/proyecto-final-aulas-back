package ar.edu.utn.frc.siga.occupancy;

import ar.edu.utn.frc.siga.AbstractIntegrationTest;
import ar.edu.utn.frc.siga.allocation.service.AllocationService;
import ar.edu.utn.frc.siga.allocation.service.command.AllocationCommand;
import ar.edu.utn.frc.siga.allocation.service.command.AllocationItem;
import ar.edu.utn.frc.siga.allocation.service.command.AllocationTarget;
import ar.edu.utn.frc.siga.cameracount.dto.response.CameraCountResponseDto;
import ar.edu.utn.frc.siga.cameracount.dto.response.CameraProbeResponseDto;
import ar.edu.utn.frc.siga.cameracount.model.CameraCountStatus;
import ar.edu.utn.frc.siga.cameracount.service.CameraCountService;
import ar.edu.utn.frc.siga.common.util.Zones;
import ar.edu.utn.frc.siga.events.model.Occurrence;
import ar.edu.utn.frc.siga.events.repository.OccurrenceRepository;
import ar.edu.utn.frc.siga.events.service.OccurrenceService;
import ar.edu.utn.frc.siga.occupancy.service.impl.AttendanceCloser;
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
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.Statement;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Sin {@code @Transactional}: el cierre commitea y toma un advisory lock. El Postgres es compartido, así que
 * cada test saca de la cola las filas ajenas antes de empezar y borra las suyas al terminar.
 */
@Import(IntegrationTestData.class)
@DisplayName("Cierre de asistencia por clase (integración)")
class AttendanceClosingIntegrationTest extends AbstractIntegrationTest {

    private static final LocalTime START = LocalTime.of(8, 0);
    private static final String CAMERA = "/v1/classrooms/{id}/camera";

    @MockitoBean
    private CameraCountService cameraCountService;

    @Autowired
    private IntegrationTestData testData;
    @Autowired
    private AttendanceCloser closer;
    @Autowired
    private MeasurementWorker worker;
    @Autowired
    private AllocationService allocationService;
    @Autowired
    private OccurrenceService occurrenceService;
    @Autowired
    private OccurrenceRepository occurrenceRepository;
    @Autowired
    private JdbcTemplate jdbcTemplate;
    @Autowired
    private DataSource dataSource;

    private Building building;
    private SubjectAndCommission academic;
    private LocalDate date;
    // Ventana ya terminada: ayer a las 23:00 local, que en UTC es el día siguiente.
    private LocalDate measuredDay;
    private final List<Long> classroomIds = new ArrayList<>();
    private final List<Long> occurrenceIds = new ArrayList<>();

    @BeforeEach
    void setUp() {
        building = testData.edificio();
        academic = testData.materiaYComision();
        date = LocalDate.now(Zones.LOCAL).plusDays(3);
        measuredDay = LocalDate.now(Zones.LOCAL).minusDays(1);
        jdbcTemplate.update("UPDATE medicion_camara SET estado = 'DISCARDED' WHERE estado IN ('PENDING', 'IN_PROGRESS')");
        jdbcTemplate.update("UPDATE medicion_camara SET cerrada_en = now() WHERE cerrada_en IS NULL");
        worker.resume();
        doReturn(new CameraProbeResponseDto(true, 1920, 1080, null, 100L))
                .when(cameraCountService).probe(anyString());
    }

    @AfterEach
    void cleanUp() {
        classroomIds.forEach(id -> jdbcTemplate.update("DELETE FROM medicion_camara WHERE id_aula = ?", id));
        occurrenceIds.forEach(id -> jdbcTemplate.update(
                "DELETE FROM asistencia_clase WHERE id_ocurrencia_clase = ?", id));
    }

    @Test
    @DisplayName("1: dos mediciones dan la más alta, 2 de 2, y marcan las filas; una DISCARDED no cuenta")
    void storesTheHighestMeasurement() throws Exception {
        Classroom a = classroomWithCamera();
        Occurrence occurrence = allocatedClass(a);
        long first = measured(occurrence, a, 1, 2, 12);
        long second = measured(occurrence, a, 2, 2, 30);
        long discarded = insert(occurrence.getId(), occurrence.getId(), a, 2, 2, "DISCARDED", 99);

        assertThat(closer.closeFinished()).isEqualTo(1);

        assertAttendance(occurrence.getId(), 30, 2, 2, false);
        Map<String, Object> attendance = attendance(occurrence.getId());
        assertThat(((java.sql.Date) attendance.get("fecha")).toLocalDate()).isEqualTo(measuredDay);
        assertThat(attendance.get("cerrada_en")).isNotNull();
        assertThat(row(first).get("cerrada_en")).isNotNull();
        assertThat(row(second).get("cerrada_en")).isNotNull();
        assertThat(row(discarded).get("cerrada_en")).isNull();
    }

    @Test
    @DisplayName("2: tres medidas y una perdida dan la más alta, 3 de 4")
    void lostMeasurementsDoNotCount() throws Exception {
        Classroom a = classroomWithCamera();
        Occurrence occurrence = allocatedClass(a);
        measured(occurrence, a, 1, 4, 10);
        measured(occurrence, a, 2, 4, 80);
        measured(occurrence, a, 3, 4, 20);
        lost(occurrence, a, 4, 4);

        closer.closeFinished();

        assertAttendance(occurrence.getId(), 80, 3, 4, false);
    }

    @Test
    @DisplayName("3: todo perdido guarda valor NULL; todo en 0 guarda 0")
    void nothingMeasuredIsNotTheSameAsNobody() throws Exception {
        Classroom a = classroomWithCamera();
        Classroom b = classroomWithCamera();
        Occurrence noSignal = allocatedClass(a);
        Occurrence empty = allocatedClass(b);
        lost(noSignal, a, 1, 2);
        lost(noSignal, a, 2, 2);
        measured(empty, b, 1, 2, 0);
        measured(empty, b, 2, 2, 0);

        assertThat(closer.closeFinished()).isEqualTo(2);

        assertAttendance(noSignal.getId(), null, 0, 2, false);
        assertAttendance(empty.getId(), 0, 2, 2, false);
    }

    @Test
    @DisplayName("4: con el worker apagado, una pendiente con el tramo cerrado pasa a LOST y la clase cierra en NULL")
    void closesWithoutTheWorker() throws Exception {
        Classroom a = classroomWithCamera();
        Occurrence occurrence = allocatedClass(a);
        long id = insert(occurrence.getId(), occurrence.getId(), a, 1, 1, "PENDING", null);

        assertThat(closer.closeFinished()).isEqualTo(1);

        assertThat(row(id).get("estado")).isEqualTo("LOST");
        assertThat(row(id).get("motivo_fallo")).isEqualTo("EXPIRED");
        assertThat(row(id).get("cerrada_en")).isNotNull();
        assertAttendance(occurrence.getId(), null, 0, 1, false);
    }

    @Test
    @DisplayName("5: con la ventana abierta no cierra aunque el tramo medido haya terminado")
    void openWindowBlocksTheClosing() throws Exception {
        Classroom a = classroomWithCamera();
        Occurrence occurrence = allocatedClass(a);
        long first = measured(occurrence, a, 1, 2, 12);
        insert(occurrence.getId(), occurrence.getId(), a, 2, 2, "DISCARDED", null);
        jdbcTemplate.update("UPDATE medicion_camara SET ventana_fin = now() + interval '30 minutes' "
                + "WHERE id_ocurrencia = ?", occurrence.getId());

        assertThat(closer.closeFinished()).isZero();

        assertThat(attendances(occurrence.getId())).isEmpty();
        assertThat(row(first).get("cerrada_en")).isNull();
    }

    @Test
    @DisplayName("5b: con el tramo abierto no cierra aunque la ventana haya terminado (clase corta)")
    void openSegmentBlocksTheClosing() throws Exception {
        Classroom a = classroomWithCamera();
        Occurrence occurrence = allocatedClass(a);
        long id = measured(occurrence, a, 1, 1, 12);
        jdbcTemplate.update("UPDATE medicion_camara SET fin_tramo = now() + interval '30 minutes' "
                + "WHERE id_medicion = ?", id);

        assertThat(closer.closeFinished()).isZero();

        assertThat(attendances(occurrence.getId())).isEmpty();
        assertThat(row(id).get("cerrada_en")).isNull();
    }

    @Test
    @DisplayName("6: una toma en curso bloquea el cierre y su resultado tardío queda en la asistencia")
    void lateResultIsNotLost() throws Exception {
        Classroom a = classroomWithCamera();
        Occurrence occurrence = allocatedClass(a);
        // Ventana dentro del horario de la clase, para que el worker la considere vigente.
        Instant classStart = date.atTime(START).atZone(Zones.LOCAL).toInstant();
        long id = insert(occurrence.getId(), occurrence.getId(), a, 1, 1, "PENDING", null);
        jdbcTemplate.update("UPDATE medicion_camara SET ventana_inicio = ?, ventana_fin = ?, "
                        + "programada_para = now() - interval '1 minute', fin_tramo = now() + interval '20 minutes' "
                        + "WHERE id_medicion = ?",
                classStart.plusSeconds(1200).atOffset(ZoneOffset.UTC),
                classStart.plusSeconds(6000).atOffset(ZoneOffset.UTC), id);
        List<Object> seenDuringTheCall = new ArrayList<>();
        when(cameraCountService.count(anyString(), anyInt(), anyString())).thenAnswer(invocation -> {
            jdbcTemplate.update("UPDATE medicion_camara SET ventana_fin = now() - interval '1 minute', "
                    + "fin_tramo = now() - interval '1 minute' WHERE id_medicion = ?", id);
            seenDuringTheCall.add(closer.closeFinished());
            seenDuringTheCall.add(attendances(occurrence.getId()).size());
            return new CameraCountResponseDto(CameraCountStatus.OK, 25, 25.4, 5, 5, Instant.now(), 1000, "yolo-test");
        });

        worker.runCycle();

        assertThat(seenDuringTheCall).containsExactly(0, 0);
        assertThat(row(id).get("estado")).isEqualTo("MEASURED");
        assertThat(closer.closeFinished()).isEqualTo(1);
        assertAttendance(occurrence.getId(), 25, 1, 1, false);
    }

    @Test
    @DisplayName("7: una toma vencida con el tramo cerrado queda LOST y la clase cierra en la misma pasada")
    void expiredLeaseIsResolvedInOnePass() throws Exception {
        Classroom a = classroomWithCamera();
        Occurrence occurrence = allocatedClass(a);
        long id = insert(occurrence.getId(), occurrence.getId(), a, 1, 1, "IN_PROGRESS", null);
        jdbcTemplate.update("UPDATE medicion_camara SET tomada_en = now() - interval '6 minutes' "
                + "WHERE id_medicion = ?", id);

        assertThat(closer.closeFinished()).isEqualTo(1);

        assertThat(row(id).get("estado")).isEqualTo("LOST");
        assertThat(((Number) row(id).get("intentos")).intValue()).isEqualTo(1);
        assertThat(row(id).get("cerrada_en")).isNotNull();
        assertAttendance(occurrence.getId(), null, 0, 1, false);
    }

    @Test
    @DisplayName("8: espejo con cámara en las dos aulas da una sola fila, de la principal, con la suma")
    void mirrorRoomsAreAddedUpInOneRow() throws Exception {
        Classroom a = classroomWithCamera();
        Classroom b = classroomWithCamera();
        Occurrence principal = allocatedClass(a);
        Long mirrorId = mirrorOf(principal, b);
        measured(principal, a, 1, 2, 20);
        measured(principal, a, 2, 2, 30);
        insert(mirrorId, principal.getId(), b, 1, 2, "MEASURED", 10);
        insert(mirrorId, principal.getId(), b, 2, 2, "MEASURED", 15);

        assertThat(closer.closeFinished()).isEqualTo(1);

        assertAttendance(principal.getId(), 45, 4, 4, false);
        assertThat(attendances(mirrorId)).isEmpty();
    }

    @Test
    @DisplayName("9: espejo con el aula del espejo sin cámara guarda el valor de la principal, parcial")
    void mirrorRoomWithoutCameraIsPartial() throws Exception {
        Classroom a = classroomWithCamera();
        Classroom b = classroom();
        Occurrence principal = allocatedClass(a);
        Long mirrorId = mirrorOf(principal, b);
        measured(principal, a, 1, 2, 20);

        closer.closeFinished();

        assertAttendance(principal.getId(), 20, 1, 2, true);
        assertThat(attendances(mirrorId)).isEmpty();
    }

    @Test
    @DisplayName("9b: con cámara solo en el aula del espejo la fila lleva el id de la principal, parcial")
    void cameraOnlyInTheMirrorStillBelongsToThePrincipal() throws Exception {
        Classroom a = classroom();
        Classroom b = classroomWithCamera();
        Occurrence principal = allocatedClass(a);
        Long mirrorId = mirrorOf(principal, b);
        insert(mirrorId, principal.getId(), b, 1, 2, "MEASURED", 18);

        closer.closeFinished();

        assertAttendance(principal.getId(), 18, 1, 2, true);
        assertThat(attendances(mirrorId)).isEmpty();
    }

    @Test
    @DisplayName("10: repetir el cierre devuelve 0 y no toca la fila")
    void secondClosingDoesNothing() throws Exception {
        Classroom a = classroomWithCamera();
        Occurrence occurrence = allocatedClass(a);
        measured(occurrence, a, 1, 1, 12);
        closer.closeFinished();
        Object updatedAt = attendance(occurrence.getId()).get("actualizado_en");

        assertThat(closer.closeFinished()).isZero();

        assertThat(attendance(occurrence.getId()).get("actualizado_en")).isEqualTo(updatedAt);
    }

    @Test
    @DisplayName("11: una medición nueva en una clase cerrada recalcula la misma fila con todas las mediciones")
    void reopenedClassUpdatesTheSameRow() throws Exception {
        Classroom a = classroomWithCamera();
        Occurrence occurrence = allocatedClass(a);
        measured(occurrence, a, 1, 2, 12);
        measured(occurrence, a, 2, 2, 30);
        closer.closeFinished();
        Object attendanceId = attendance(occurrence.getId()).get("id_asistencia");

        long third = measured(occurrence, a, 3, 3, 21);
        assertThat(closer.closeFinished()).isEqualTo(1);

        assertThat(attendance(occurrence.getId()).get("id_asistencia")).isEqualTo(attendanceId);
        assertAttendance(occurrence.getId(), 30, 3, 3, false);
        assertThat(row(third).get("cerrada_en")).isNotNull();
    }

    @Test
    @DisplayName("11b: reabierta sin mediciones de un aula asignada conserva la fila y marca las mediciones")
    void reopenedClassWithoutMatchingRoomsKeepsTheRow() throws Exception {
        Classroom a = classroomWithCamera();
        Classroom unassigned = classroom();
        Occurrence occurrence = allocatedClass(a);
        long id = measured(occurrence, a, 1, 1, 12);
        closer.closeFinished();
        Map<String, Object> before = attendance(occurrence.getId());

        jdbcTemplate.update("UPDATE medicion_camara SET id_aula = ?, cantidad = 50, cerrada_en = NULL "
                + "WHERE id_medicion = ?", unassigned.getId(), id);
        assertThat(closer.closeFinished()).isEqualTo(1);

        assertThat(attendance(occurrence.getId())).isEqualTo(before);
        assertThat(row(id).get("cerrada_en")).isNotNull();
    }

    @Test
    @DisplayName("12: dos cierres simultáneos dejan una sola fila y ninguno falla")
    void concurrentClosingsCreateOneRow() throws Exception {
        Classroom a = classroomWithCamera();
        Occurrence occurrence = allocatedClass(a);
        measured(occurrence, a, 1, 1, 12);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try (Connection blocker = dataSource.getConnection()) {
            // Se retiene el lock de planificación para que los dos cierres estén en curso a la vez.
            blocker.setAutoCommit(false);
            try (Statement statement = blocker.createStatement()) {
                statement.execute("SELECT pg_advisory_xact_lock(hashtext('medicion_camara_plan'), 0)");
            }
            Future<Integer> first = executor.submit(closer::closeFinished);
            Future<Integer> second = executor.submit(closer::closeFinished);
            awaitLockWaiters(2);
            blocker.commit();

            assertThat(List.of(first.get(30, TimeUnit.SECONDS), second.get(30, TimeUnit.SECONDS)))
                    .containsExactlyInAnyOrder(1, 0);
        } finally {
            executor.shutdownNow();
        }

        assertThat(attendances(occurrence.getId())).hasSize(1);
    }

    @Test
    @DisplayName("13: eliminar la cámara antes del cierre conserva lo medido, 1 de 2")
    void deletedCameraKeepsWhatWasMeasured() throws Exception {
        Classroom a = classroomWithCamera();
        Occurrence occurrence = allocatedClass(a);
        measured(occurrence, a, 1, 2, 17);
        long pending = insert(occurrence.getId(), occurrence.getId(), a, 2, 2, "PENDING", null);

        mockMvc.perform(delete(CAMERA, a.getId()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"currentPassword\":\"integration-test-fixture-password\"}")).andExpect(status().isNoContent());
        closer.closeFinished();

        assertThat(row(pending).get("estado")).isEqualTo("DISCARDED");
        assertAttendance(occurrence.getId(), 17, 1, 2, false);
    }

    @Test
    @DisplayName("14: la comisión dada de baja después de medir no impide guardar el valor")
    void deactivatedCommissionKeepsTheValue() throws Exception {
        Classroom a = classroomWithCamera();
        Occurrence occurrence = allocatedClass(a);
        measured(occurrence, a, 1, 1, 22);
        jdbcTemplate.update("UPDATE comision SET eliminado_en = now() WHERE id_comision = ?",
                academic.commissionId());

        closer.closeFinished();

        assertAttendance(occurrence.getId(), 22, 1, 1, false);
    }

    private Classroom classroom() {
        Classroom classroom = testData.aula(building);
        classroomIds.add(classroom.getId());
        return classroom;
    }

    private Classroom classroomWithCamera() throws Exception {
        Classroom classroom = classroom();
        mockMvc.perform(post(CAMERA, classroom.getId()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"rtspUrl\":\"rtsp://u:p@172.16.1.10:554/Streaming/Channels/101\",\"currentPassword\":\"integration-test-fixture-password\"}"))
                .andExpect(status().isCreated());
        return classroom;
    }

    private Occurrence allocatedClass(Classroom classroom) {
        Long eventId = testData.eventoRecurrente(academic.subjectId(), academic.commissionId(),
                date.getDayOfWeek(), START, 120, date, date, 30);
        Occurrence occurrence = occurrenceRepository.findByEvent_Id(eventId).getFirst();
        occurrenceIds.add(occurrence.getId());
        allocate(occurrence.getId(), classroom);
        return occurrence;
    }

    private Long mirrorOf(Occurrence principal, Classroom classroom) {
        Long mirrorId = occurrenceService.createSimultaneous(principal.getId(), 1).getFirst();
        occurrenceIds.add(mirrorId);
        allocate(mirrorId, classroom);
        return mirrorId;
    }

    private void allocate(Long occurrenceId, Classroom classroom) {
        asFixtureUser(() -> allocationService.allocate(AllocationCommand.manual(List.of(new AllocationItem(
                new AllocationTarget.Occurrences(List.of(occurrenceId)), classroom.getId())), "prueba")));
    }

    private long measured(Occurrence occurrence, Classroom classroom, int segment, int segments, int count) {
        return insert(occurrence.getId(), occurrence.getId(), classroom, segment, segments, "MEASURED", count);
    }

    private long lost(Occurrence occurrence, Classroom classroom, int segment, int segments) {
        long id = insert(occurrence.getId(), occurrence.getId(), classroom, segment, segments, "LOST", null);
        jdbcTemplate.update("UPDATE medicion_camara SET motivo_fallo = 'NO_SIGNAL' WHERE id_medicion = ?", id);
        return id;
    }

    /** Inserta con la ventana y el tramo ya terminados. */
    private long insert(Long occurrenceId, Long classOccurrenceId, Classroom classroom, int segment, int segments,
                        String measurementStatus, Integer count) {
        var windowStart = measuredDay.atTime(23, 0).atZone(Zones.LOCAL).toOffsetDateTime();
        var windowEnd = windowStart.plusMinutes(10);
        return jdbcTemplate.queryForObject("""
                INSERT INTO medicion_camara (id_medicion, id_ocurrencia, id_ocurrencia_clase, id_aula, tramo,
                    cantidad_tramos, ventana_inicio, ventana_fin, programada_para, fin_tramo, estado, cantidad,
                    creado_en, actualizado_en)
                VALUES (nextval('medicion_camara_id_medicion_seq'), ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?,
                    now() AT TIME ZONE 'UTC', now() AT TIME ZONE 'UTC')
                RETURNING id_medicion
                """, Long.class, occurrenceId, classOccurrenceId, classroom.getId(), segment, segments,
                windowStart, windowEnd, windowStart, windowEnd, measurementStatus, count);
    }

    private void awaitLockWaiters(int expected) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        int waiting = 0;
        while (waiting < expected && System.nanoTime() < deadline) {
            Thread.sleep(50);
            waiting = jdbcTemplate.queryForObject(
                    "SELECT count(*) FROM pg_locks WHERE locktype = 'advisory' AND NOT granted", Integer.class);
        }
        assertThat(waiting).as("cierres esperando el lock").isEqualTo(expected);
    }

    private Map<String, Object> row(long id) {
        return jdbcTemplate.queryForMap("SELECT * FROM medicion_camara WHERE id_medicion = ?", id);
    }

    private List<Map<String, Object>> attendances(Long classOccurrenceId) {
        return jdbcTemplate.queryForList("SELECT * FROM asistencia_clase WHERE id_ocurrencia_clase = ?",
                classOccurrenceId);
    }

    private Map<String, Object> attendance(Long classOccurrenceId) {
        List<Map<String, Object>> rows = attendances(classOccurrenceId);
        assertThat(rows).hasSize(1);
        return rows.getFirst();
    }

    private void assertAttendance(Long classOccurrenceId, Integer value, int valid, int planned, boolean partial) {
        Map<String, Object> attendance = attendance(classOccurrenceId);
        assertThat(attendance.get("valor")).as("valor").isEqualTo(value);
        assertThat(((Number) attendance.get("mediciones_validas")).intValue()).as("válidas").isEqualTo(valid);
        assertThat(((Number) attendance.get("mediciones_planificadas")).intValue()).as("planificadas")
                .isEqualTo(planned);
        assertThat(attendance.get("parcial")).as("parcial").isEqualTo(partial);
    }
}
