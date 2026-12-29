package ar.edu.utn.frc.siga.occupancy.service.impl;

import ar.edu.utn.frc.siga.allocation.service.AllocationService;
import ar.edu.utn.frc.siga.common.util.Zones;
import ar.edu.utn.frc.siga.events.dto.response.OccurrenceSlotDto;
import ar.edu.utn.frc.siga.events.model.OccurrenceStatus;
import ar.edu.utn.frc.siga.events.service.OccurrenceService;
import ar.edu.utn.frc.siga.occupancy.config.OccupancyProperties;
import ar.edu.utn.frc.siga.occupancy.model.CameraMeasurement;
import ar.edu.utn.frc.siga.occupancy.model.ClassAttendance;
import ar.edu.utn.frc.siga.occupancy.model.MeasurementStatus;
import ar.edu.utn.frc.siga.occupancy.repository.CameraMeasurementRepository;
import ar.edu.utn.frc.siga.occupancy.repository.ClassAttendanceRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("AttendanceCloser")
class AttendanceCloserTest {

    private static final Instant NOW = Instant.parse("2026-12-28T15:00:00Z");
    private static final LocalDate DAY = LocalDate.of(2026, 12, 27);
    // 23:00 local: en UTC ya es el día siguiente.
    private static final Instant WINDOW_START = DAY.atTime(23, 0).atZone(Zones.LOCAL).toInstant();

    @Mock
    private CameraMeasurementRepository measurementRepository;
    @Mock
    private ClassAttendanceRepository attendanceRepository;
    @Mock
    private MeasurementQueue queue;
    @Mock
    private OccurrenceService occurrenceService;
    @Mock
    private AllocationService allocationService;
    @Captor
    private ArgumentCaptor<List<ClassAttendance>> saved;

    private AttendanceCloser closer;

    @BeforeEach
    void setUp() {
        OccupancyProperties properties = new OccupancyProperties();
        properties.getWorker().setLease(Duration.ofMinutes(7));
        closer = new AttendanceCloser(measurementRepository, attendanceRepository, queue, occurrenceService,
                allocationService, properties, Clock.fixed(NOW, ZoneOffset.UTC));
    }

    @Test
    @DisplayName("toma el lock antes que nada y libera las tomas vencidas antes de vencer los tramos")
    void locksFirstAndReleasesLeasesBeforeExpiringSegments() {
        when(measurementRepository.findClosableClassOccurrenceIds(NOW)).thenReturn(List.of());

        closer.closeFinished();

        InOrder order = inOrder(measurementRepository, queue);
        order.verify(measurementRepository).lockPlanning();
        order.verify(queue).releaseExpiredLeases(NOW.minus(Duration.ofMinutes(7)));
        order.verify(measurementRepository).expireClosedSegments(NOW);
        order.verify(measurementRepository).findClosableClassOccurrenceIds(NOW);
        order.verifyNoMoreInteractions();
    }

    @Test
    @DisplayName("sin candidatas devuelve 0 y no consulta events ni allocation ni escribe")
    void withoutCandidatesDoesNothingElse() {
        when(measurementRepository.findClosableClassOccurrenceIds(NOW)).thenReturn(List.of());

        assertThat(closer.closeFinished()).isZero();

        verifyNoInteractions(occurrenceService, allocationService, attendanceRepository);
    }

    @Test
    @DisplayName("con 3 clases consulta una sola vez cada servicio, guarda en lote y las marca cerradas")
    void threeClassesUseOneCallPerService() {
        List<Long> classIds = List.of(1L, 2L, 3L);
        when(measurementRepository.findClosableClassOccurrenceIds(NOW)).thenReturn(classIds);
        when(measurementRepository.findByStatusNotAndClassOccurrenceIdIn(MeasurementStatus.DISCARDED, classIds))
                .thenReturn(List.of(
                        measured(1L, 1L, 10L, 1, 20), measured(1L, 1L, 10L, 2, 30),
                        measured(11L, 1L, 11L, 1, 15),
                        measured(2L, 2L, 20L, 1, 8),
                        measured(3L, 3L, 30L, 1, 0)));
        when(occurrenceService.findMirrors(classIds)).thenReturn(List.of(mirror(11L, 1L)));
        when(allocationService.findClassroomIdsByOccurrences(List.of(1L, 2L, 3L, 11L)))
                .thenReturn(Map.of(1L, 10L, 11L, 11L, 2L, 20L, 3L, 30L));

        assertThat(closer.closeFinished()).isEqualTo(3);

        verify(occurrenceService).findMirrors(classIds);
        verify(allocationService).findClassroomIdsByOccurrences(any());
        verifyNoMoreInteractions(occurrenceService, allocationService);
        verify(attendanceRepository).saveAll(saved.capture());
        assertThat(saved.getValue())
                .extracting(ClassAttendance::getClassOccurrenceId, ClassAttendance::getValue,
                        ClassAttendance::getValidMeasurements, ClassAttendance::getPlannedMeasurements,
                        ClassAttendance::isPartial, ClassAttendance::getDate, ClassAttendance::getClosedAt)
                .containsExactly(
                        tuple(1L, 45, 3, 4, false, DAY, NOW),
                        tuple(2L, 8, 1, 2, false, DAY, NOW),
                        tuple(3L, 0, 1, 2, false, DAY, NOW));
        verify(measurementRepository).markClosed(classIds, NOW);
    }

    @Test
    @DisplayName("no cuenta las mediciones de un aula que la ocurrencia ya no tiene asignada")
    void ignoresMeasurementsOfUnassignedClassrooms() {
        List<Long> classIds = List.of(1L);
        when(measurementRepository.findClosableClassOccurrenceIds(NOW)).thenReturn(classIds);
        when(measurementRepository.findByStatusNotAndClassOccurrenceIdIn(MeasurementStatus.DISCARDED, classIds))
                .thenReturn(List.of(measured(1L, 1L, 10L, 1, 12), measured(1L, 1L, 99L, 1, 80)));
        when(allocationService.findClassroomIdsByOccurrences(classIds)).thenReturn(Map.of(1L, 10L));

        closer.closeFinished();

        verify(attendanceRepository).saveAll(saved.capture());
        assertThat(saved.getValue()).singleElement()
                .extracting(ClassAttendance::getValue, ClassAttendance::getValidMeasurements,
                        ClassAttendance::getPlannedMeasurements)
                .containsExactly(12, 1, 2);
    }

    private static CameraMeasurement measured(Long occurrenceId, Long classId, Long classroomId, int segment,
                                              int count) {
        return CameraMeasurement.builder()
                .occurrenceId(occurrenceId)
                .classOccurrenceId(classId)
                .classroomId(classroomId)
                .segment(segment)
                .segmentCount(2)
                .windowStart(WINDOW_START)
                .status(MeasurementStatus.MEASURED)
                .count(count)
                .build();
    }

    private static OccurrenceSlotDto mirror(Long occurrenceId, Long principalId) {
        return new OccurrenceSlotDto(occurrenceId, 1L, DAY, null, null, OccurrenceStatus.values()[0], 30, 2, null,
                null, null, principalId);
    }
}
