package ar.edu.utn.frc.siga.occupancy.service.impl;

import ar.edu.utn.frc.siga.academic.dto.response.HolidayResponseDto;
import ar.edu.utn.frc.siga.academic.model.HolidayOrigin;
import ar.edu.utn.frc.siga.academic.service.HolidayService;
import ar.edu.utn.frc.siga.allocation.service.AllocationService;
import ar.edu.utn.frc.siga.events.dto.response.OccurrenceSlotDto;
import ar.edu.utn.frc.siga.events.model.OccurrenceStatus;
import ar.edu.utn.frc.siga.events.service.OccurrenceService;
import ar.edu.utn.frc.siga.occupancy.config.OccupancyProperties;
import ar.edu.utn.frc.siga.occupancy.model.CameraMeasurement;
import ar.edu.utn.frc.siga.occupancy.model.MeasurementStatus;
import ar.edu.utn.frc.siga.occupancy.repository.CameraMeasurementRepository;
import ar.edu.utn.frc.siga.occupancy.repository.ClassroomCameraRepository;
import ar.edu.utn.frc.siga.settings.api.SettingsReader;
import ar.edu.utn.frc.siga.settings.model.SettingKey;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.random.RandomGenerator;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("MeasurementPlanningServiceImpl")
class MeasurementPlanningServiceImplTest {

    private static final Instant NOW = Instant.parse("2026-12-28T12:00:00Z");
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 28);

    @Mock
    private ClassroomCameraRepository cameraRepository;
    @Mock
    private CameraMeasurementRepository measurementRepository;
    @Mock
    private OccurrenceService occurrenceService;
    @Mock
    private AllocationService allocationService;
    @Mock
    private HolidayService holidayService;
    @Mock
    private SettingsReader settingsReader;

    private MeasurementPlanningServiceImpl service;

    @BeforeEach
    void setUp() {
        OccupancyProperties properties = new OccupancyProperties();
        properties.getPlanning().setHorizonDays(2);
        RandomGenerator lowest = new RandomGenerator() {
            @Override
            public int nextInt(int bound) {
                return 0;
            }

            @Override
            public long nextLong() {
                return 0;
            }
        };
        service = new MeasurementPlanningServiceImpl(cameraRepository, measurementRepository, occurrenceService,
                allocationService, holidayService, settingsReader, properties, Clock.fixed(NOW, ZoneOffset.UTC), lowest);
        lenient().when(settingsReader.getInt(SettingKey.OCCUPANCY_MEASUREMENT_MARGIN_MINUTES)).thenReturn(20);
        lenient().when(settingsReader.getInt(SettingKey.OCCUPANCY_MEASUREMENT_TWO_SAMPLES_MAX_MINUTES))
                .thenReturn(120);
        lenient().when(settingsReader.getInt(SettingKey.OCCUPANCY_MEASUREMENT_THREE_SAMPLES_MAX_MINUTES))
                .thenReturn(180);
    }

    private static OccurrenceSlotDto slot(long occurrenceId, LocalDate date, LocalTime start, int minutes,
                                          Long mirrorOf) {
        return new OccurrenceSlotDto(occurrenceId, 1L, date, start, start.plusMinutes(minutes),
                OccurrenceStatus.NEEDS_ROOM, 30, 1, null, null, null, mirrorOf);
    }

    @SuppressWarnings("unchecked")
    private List<CameraMeasurement> created() {
        ArgumentCaptor<List<CameraMeasurement>> captor = ArgumentCaptor.forClass(List.class);
        verify(measurementRepository).saveAll(captor.capture());
        return captor.getValue();
    }

    @Test
    @DisplayName("planHorizon sin aulas con cámara no consulta ocurrencias y descarta las pendientes futuras")
    void planHorizonWithoutCamerasDoesNotQueryOccurrences() {
        CameraMeasurement stale = CameraMeasurement.builder().occurrenceId(1L).classOccurrenceId(1L).classroomId(5L)
                .segment(1).segmentCount(1).windowStart(NOW).windowEnd(NOW).scheduledAt(NOW.plusSeconds(3600))
                .status(MeasurementStatus.PENDING).build();
        when(cameraRepository.findAllClassroomIds()).thenReturn(Set.of());
        when(measurementRepository.findByStatusAndScheduledAtAfter(MeasurementStatus.PENDING, NOW))
                .thenReturn(List.of(stale));

        service.planHorizon();

        verifyNoInteractions(occurrenceService, allocationService);
        assertThat(stale.getStatus()).isEqualTo(MeasurementStatus.DISCARDED);
        verify(measurementRepository).lockPlanning();
    }

    @Test
    @DisplayName("planHorizon con cámaras pide las ocurrencias de hoy a hoy + horizonte - 1")
    void planHorizonQueriesTheHorizonRange() {
        when(cameraRepository.findAllClassroomIds()).thenReturn(Set.of(5L));
        when(occurrenceService.findSlotsBetween(any(), any())).thenReturn(List.of());

        service.planHorizon();

        verify(occurrenceService).findSlotsBetween(TODAY, TODAY.plusDays(1));
    }

    @Test
    @DisplayName("el día de hoy se toma en hora de Argentina: a las 01:00 UTC todavía es el día anterior")
    void todayIsComputedInArgentinaTime() {
        OccupancyProperties properties = new OccupancyProperties();
        properties.getPlanning().setHorizonDays(1);
        MeasurementPlanningServiceImpl lateService = new MeasurementPlanningServiceImpl(cameraRepository,
                measurementRepository, occurrenceService, allocationService, holidayService, settingsReader, properties,
                Clock.fixed(Instant.parse("2026-12-28T01:00:00Z"), ZoneOffset.UTC), RandomGenerator.getDefault());
        when(cameraRepository.findAllClassroomIds()).thenReturn(Set.of(5L));
        when(occurrenceService.findSlotsBetween(any(), any())).thenReturn(List.of());

        lateService.planHorizon();

        verify(occurrenceService).findSlotsBetween(LocalDate.of(2026, 12, 27), LocalDate.of(2026, 12, 27));
    }

    @Test
    @DisplayName("una ocurrencia a las 08:00 de Argentina se planifica con inicio 11:00 UTC")
    void argentinaEightIsElevenUtc() {
        when(cameraRepository.findAllClassroomIds()).thenReturn(Set.of(5L));
        when(occurrenceService.findSlotsBetween(any(), any()))
                .thenReturn(List.of(slot(10L, TODAY.plusDays(1), LocalTime.of(8, 0), 120, null)));
        when(allocationService.findClassroomIdsByOccurrences(anyCollection())).thenReturn(Map.of(10L, 5L));
        when(measurementRepository.findByStatusAndScheduledAtAfter(MeasurementStatus.PENDING, NOW))
                .thenReturn(List.of());

        service.planHorizon();

        List<CameraMeasurement> created = created();
        assertThat(created).hasSize(2);
        assertThat(created.get(0).getWindowStart()).isEqualTo(Instant.parse("2026-12-29T11:20:00Z"));
        assertThat(created.get(0).getWindowEnd()).isEqualTo(Instant.parse("2026-12-29T12:40:00Z"));
        assertThat(created.get(0).getScheduledAt()).isEqualTo(Instant.parse("2026-12-29T11:20:00Z"));
        assertThat(created.get(1).getScheduledAt()).isEqualTo(Instant.parse("2026-12-29T12:00:00Z"));
    }

    @Test
    @DisplayName("un espejo toma su id_ocurrencia_clase de la principal y la principal el suyo")
    void mirrorTakesTheClassOccurrenceIdOfThePrincipal() {
        when(cameraRepository.findAllClassroomIds()).thenReturn(Set.of(5L, 6L));
        when(occurrenceService.findSlotsBetween(any(), any())).thenReturn(List.of(
                slot(10L, TODAY.plusDays(1), LocalTime.of(8, 0), 40, null),
                slot(11L, TODAY.plusDays(1), LocalTime.of(8, 0), 40, 10L)));
        when(allocationService.findClassroomIdsByOccurrences(anyCollection())).thenReturn(Map.of(10L, 5L, 11L, 6L));
        when(measurementRepository.findByStatusAndScheduledAtAfter(MeasurementStatus.PENDING, NOW))
                .thenReturn(List.of());

        service.planHorizon();

        List<CameraMeasurement> created = created();
        assertThat(created).hasSize(2);
        assertThat(created).filteredOn(m -> m.getOccurrenceId() == 10L)
                .singleElement().satisfies(m -> {
                    assertThat(m.getClassOccurrenceId()).isEqualTo(10L);
                    assertThat(m.getClassroomId()).isEqualTo(5L);
                });
        assertThat(created).filteredOn(m -> m.getOccurrenceId() == 11L)
                .singleElement().satisfies(m -> {
                    assertThat(m.getClassOccurrenceId()).isEqualTo(10L);
                    assertThat(m.getClassroomId()).isEqualTo(6L);
                });
    }

    @Test
    @DisplayName("planHorizon ignora ocurrencias sin aula o con aula sin cámara")
    void occurrencesWithoutCameraClassroomAreSkipped() {
        when(cameraRepository.findAllClassroomIds()).thenReturn(Set.of(5L));
        when(occurrenceService.findSlotsBetween(any(), any())).thenReturn(List.of(
                slot(10L, TODAY.plusDays(1), LocalTime.of(8, 0), 120, null),
                slot(11L, TODAY.plusDays(1), LocalTime.of(10, 0), 120, null),
                slot(12L, TODAY.plusDays(1), LocalTime.of(12, 0), 120, null)));
        when(allocationService.findClassroomIdsByOccurrences(anyCollection())).thenReturn(Map.of(10L, 5L, 11L, 9L));
        when(measurementRepository.findByStatusAndScheduledAtAfter(MeasurementStatus.PENDING, NOW))
                .thenReturn(List.of());

        service.planHorizon();

        assertThat(created()).extracting(CameraMeasurement::getOccurrenceId).containsOnly(10L);
    }

    @Test
    @DisplayName("en un feriado no se crean mediciones y se descartan las que ya estaban; el día hábil se planifica")
    void holidaysAreNotMeasured() {
        CameraMeasurement planned = CameraMeasurement.builder().occurrenceId(10L).classOccurrenceId(10L)
                .classroomId(5L).segment(1).segmentCount(1)
                .windowStart(Instant.parse("2026-12-29T11:20:00Z")).windowEnd(Instant.parse("2026-12-29T11:20:00Z"))
                .scheduledAt(Instant.parse("2026-12-29T11:20:00Z")).status(MeasurementStatus.PENDING).build();
        when(cameraRepository.findAllClassroomIds()).thenReturn(Set.of(5L));
        when(holidayService.findBetween(TODAY, TODAY.plusDays(1)))
                .thenReturn(List.of(new HolidayResponseDto(TODAY.plusDays(1), "Feriado", HolidayOrigin.SYSACAD)));
        when(occurrenceService.findSlotsBetween(any(), any())).thenReturn(List.of(
                slot(10L, TODAY.plusDays(1), LocalTime.of(8, 0), 40, null),
                slot(11L, TODAY, LocalTime.of(18, 0), 40, null)));
        when(allocationService.findClassroomIdsByOccurrences(anyCollection()))
                .thenReturn(Map.of(10L, 5L, 11L, 5L));
        when(measurementRepository.findByStatusAndScheduledAtAfter(MeasurementStatus.PENDING, NOW))
                .thenReturn(List.of(planned));

        service.planHorizon();

        assertThat(planned.getStatus()).isEqualTo(MeasurementStatus.DISCARDED);
        assertThat(created()).extracting(CameraMeasurement::getOccurrenceId).containsOnly(11L);
    }

    @Test
    @DisplayName("planClassroom solo planifica el aula pedida y no mira las pendientes de otras")
    void planClassroomIsRestrictedToThatClassroom() {
        when(occurrenceService.findSlotsBetween(any(), any())).thenReturn(List.of(
                slot(10L, TODAY.plusDays(1), LocalTime.of(8, 0), 40, null),
                slot(11L, TODAY.plusDays(1), LocalTime.of(9, 0), 40, null)));
        when(allocationService.findClassroomIdsByOccurrences(anyCollection())).thenReturn(Map.of(10L, 5L, 11L, 6L));
        when(measurementRepository.findByStatusAndClassroomId(MeasurementStatus.PENDING, 5L)).thenReturn(List.of());

        service.planClassroom(5L);

        assertThat(created()).extracting(CameraMeasurement::getClassroomId).containsOnly(5L);
        verify(measurementRepository, never()).findByStatusAndScheduledAtAfter(any(), any());
        verify(measurementRepository).lockPlanning();
    }

    @Test
    @DisplayName("planClassroom cuenta como ocupado el tramo medido del aula y no toca las filas de otra aula")
    void planClassroomCountsTakenSegmentsOfThatClassroomOnly() {
        Instant start = TODAY.plusDays(1).atTime(8, 0).atZone(ar.edu.utn.frc.siga.common.util.Zones.LOCAL).toInstant();
        when(occurrenceService.findSlotsBetween(any(), any()))
                .thenReturn(List.of(slot(10L, TODAY.plusDays(1), LocalTime.of(8, 0), 120, null)));
        when(allocationService.findClassroomIdsByOccurrences(anyCollection())).thenReturn(Map.of(10L, 5L));
        when(measurementRepository.findByStatusAndClassroomId(MeasurementStatus.PENDING, 5L)).thenReturn(List.of());
        CameraMeasurement measured = CameraMeasurement.builder().occurrenceId(10L).classOccurrenceId(10L)
                .classroomId(5L).segment(1).segmentCount(2).windowStart(start.plusSeconds(1200))
                .windowEnd(start.plusSeconds(6000)).scheduledAt(start.plusSeconds(1800))
                .segmentEnd(start.plusSeconds(3600)).status(MeasurementStatus.MEASURED).build();
        CameraMeasurement otherClassroom = CameraMeasurement.builder().occurrenceId(10L).classOccurrenceId(10L)
                .classroomId(6L).segment(1).segmentCount(2).windowStart(start).windowEnd(start)
                .scheduledAt(start.plusSeconds(1800)).segmentEnd(start.plusSeconds(3600))
                .status(MeasurementStatus.PENDING).build();
        when(measurementRepository.findByStatusNotAndOccurrenceIdIn(eq(MeasurementStatus.DISCARDED), anyCollection()))
                .thenReturn(List.of(measured, otherClassroom));

        service.planClassroom(5L);

        assertThat(otherClassroom.getStatus()).isEqualTo(MeasurementStatus.PENDING);
        assertThat(created()).extracting(CameraMeasurement::getSegment).containsExactly(2);
    }

    @Test
    @DisplayName("discardClassroom toma el lock y pasa a DISCARDED las pendientes del aula")
    void discardClassroomDiscardsPendingRows() {
        CameraMeasurement row = CameraMeasurement.builder().occurrenceId(1L).classOccurrenceId(1L).classroomId(5L)
                .segment(1).segmentCount(1).windowStart(NOW).windowEnd(NOW).scheduledAt(NOW)
                .status(MeasurementStatus.PENDING).build();
        when(measurementRepository.findByStatusAndClassroomId(MeasurementStatus.PENDING, 5L))
                .thenReturn(List.of(row));

        service.discardClassroom(5L);

        assertThat(row.getStatus()).isEqualTo(MeasurementStatus.DISCARDED);
        var order = inOrder(measurementRepository);
        order.verify(measurementRepository).lockPlanning();
        order.verify(measurementRepository).saveAll(List.of(row));
    }

    @Test
    @DisplayName("apply hace flush de las descartadas antes de insertar las nuevas")
    void discardedRowsAreFlushedBeforeInsertingNewOnes() {
        CameraMeasurement stale = CameraMeasurement.builder().occurrenceId(10L).classOccurrenceId(10L)
                .classroomId(5L).segment(1).segmentCount(1)
                .windowStart(Instant.parse("2026-12-29T10:00:00Z")).windowEnd(Instant.parse("2026-12-29T10:00:00Z"))
                .scheduledAt(Instant.parse("2026-12-29T10:00:00Z")).status(MeasurementStatus.PENDING).build();
        when(cameraRepository.findAllClassroomIds()).thenReturn(Set.of(5L));
        when(occurrenceService.findSlotsBetween(any(), any()))
                .thenReturn(List.of(slot(10L, TODAY.plusDays(1), LocalTime.of(8, 0), 40, null)));
        when(allocationService.findClassroomIdsByOccurrences(anyCollection())).thenReturn(Map.of(10L, 5L));
        when(measurementRepository.findByStatusAndScheduledAtAfter(MeasurementStatus.PENDING, NOW))
                .thenReturn(List.of(stale));
        when(measurementRepository.findByStatusNotAndOccurrenceIdIn(any(), anyCollection())).thenReturn(List.of(stale));

        service.planHorizon();

        assertThat(stale.getStatus()).isEqualTo(MeasurementStatus.DISCARDED);
        var order = inOrder(measurementRepository);
        order.verify(measurementRepository).saveAllAndFlush(List.of(stale));
        order.verify(measurementRepository).saveAll(any());
    }
}
