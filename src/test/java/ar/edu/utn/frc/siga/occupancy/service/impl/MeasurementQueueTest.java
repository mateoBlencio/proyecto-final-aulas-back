package ar.edu.utn.frc.siga.occupancy.service.impl;

import ar.edu.utn.frc.siga.occupancy.model.CameraMeasurement;
import ar.edu.utn.frc.siga.occupancy.model.ClassroomCamera;
import ar.edu.utn.frc.siga.occupancy.model.MeasurementFailure;
import ar.edu.utn.frc.siga.occupancy.model.MeasurementStatus;
import ar.edu.utn.frc.siga.occupancy.repository.CameraMeasurementRepository;
import ar.edu.utn.frc.siga.occupancy.repository.ClassroomCameraRepository;
import ar.edu.utn.frc.siga.occupancy.service.impl.MeasurementOutcome.Counted;
import ar.edu.utn.frc.siga.occupancy.service.impl.MeasurementOutcome.Permanent;
import ar.edu.utn.frc.siga.occupancy.service.impl.MeasurementOutcome.Retryable;
import ar.edu.utn.frc.siga.occupancy.service.impl.MeasurementOutcome.ServiceDown;
import ar.edu.utn.frc.siga.occupancy.service.impl.MeasurementQueue.Empty;
import ar.edu.utn.frc.siga.occupancy.service.impl.MeasurementQueue.Skipped;
import ar.edu.utn.frc.siga.occupancy.service.impl.MeasurementQueue.TakeResult;
import ar.edu.utn.frc.siga.occupancy.service.impl.MeasurementQueue.Taken;
import ar.edu.utn.frc.siga.occupancy.service.impl.MeasurementQueue.TakenMeasurement;
import ar.edu.utn.frc.siga.settings.api.SettingsReader;
import ar.edu.utn.frc.siga.settings.model.SettingKey;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("MeasurementQueue")
class MeasurementQueueTest {

    private static final Instant NOW = Instant.parse("2026-12-28T10:40:00Z");
    private static final Instant SEGMENT_END = Instant.parse("2026-12-28T11:00:00Z");
    private static final String SECRET = "v1:clave-secreta";

    @Mock
    private CameraMeasurementRepository measurementRepository;
    @Mock
    private ClassroomCameraRepository cameraRepository;
    @Mock
    private MeasurementTargetValidator validator;
    @Mock
    private SettingsReader settingsReader;

    private MeasurementQueue queue;

    @BeforeEach
    void setUp() {
        queue = new MeasurementQueue(measurementRepository, cameraRepository, validator, settingsReader);
        lenient().when(settingsReader.getInt(SettingKey.OCCUPANCY_MEASUREMENT_RETRY_MINUTES)).thenReturn(5);
    }

    private static CameraMeasurement row(long id, MeasurementStatus status, Instant takenAt, Instant segmentEnd) {
        return CameraMeasurement.builder().id(id).occurrenceId(1L).classOccurrenceId(1L).classroomId(5L)
                .segment(1).segmentCount(2).windowStart(NOW).windowEnd(SEGMENT_END).scheduledAt(NOW)
                .segmentEnd(segmentEnd).status(status).takenAt(takenAt).build();
    }

    private static CameraMeasurement inProgress() {
        return row(7L, MeasurementStatus.IN_PROGRESS, NOW, SEGMENT_END);
    }

    private static TakenMeasurement taken() {
        return new TakenMeasurement(7L, 5L, NOW, NOW, SECRET);
    }

    private void givenInProgressRow(CameraMeasurement row, boolean current) {
        when(measurementRepository.findById(7L)).thenReturn(Optional.of(row));
        when(validator.isCurrent(row)).thenReturn(current);
    }

    @Test
    @DisplayName("complete con la fila ya devuelta a PENDING no cambia nada")
    void completeIgnoresARowThatIsNoLongerInProgress() {
        CameraMeasurement row = row(7L, MeasurementStatus.PENDING, null, SEGMENT_END);
        when(measurementRepository.findById(7L)).thenReturn(Optional.of(row));

        queue.complete(taken(), new Counted(3, 3.0, 5, "m", NOW), NOW);

        assertThat(row.getStatus()).isEqualTo(MeasurementStatus.PENDING);
        assertThat(row.getCount()).isNull();
        verify(measurementRepository, never()).save(any());
    }

    @Test
    @DisplayName("complete con otro takenAt (la tomó otra pasada) no cambia nada")
    void completeIgnoresARowTakenAgain() {
        CameraMeasurement row = row(7L, MeasurementStatus.IN_PROGRESS, NOW.plusSeconds(60), SEGMENT_END);
        when(measurementRepository.findById(7L)).thenReturn(Optional.of(row));

        queue.complete(taken(), new Counted(3, 3.0, 5, "m", NOW), NOW);

        assertThat(row.getStatus()).isEqualTo(MeasurementStatus.IN_PROGRESS);
        assertThat(row.getCount()).isNull();
        verify(measurementRepository, never()).save(any());
    }

    @Test
    @DisplayName("Counted deja MEASURED con cantidad, estimado, muestras, modelo y hora medida")
    void countedMarksTheRowMeasured() {
        CameraMeasurement row = inProgress();
        givenInProgressRow(row, true);
        Instant measuredAt = Instant.parse("2026-12-28T10:39:50Z");

        queue.complete(taken(), new Counted(12, 11.6, 4, "yolo-x", measuredAt), NOW);

        assertThat(row.getStatus()).isEqualTo(MeasurementStatus.MEASURED);
        assertThat(row.getCount()).isEqualTo(12);
        assertThat(row.getEstimate()).isEqualTo(11.6);
        assertThat(row.getSamplesOk()).isEqualTo(4);
        assertThat(row.getModel()).isEqualTo("yolo-x");
        assertThat(row.getMeasuredAt()).isEqualTo(measuredAt);
        verify(measurementRepository).save(row);
    }

    @Test
    @DisplayName("Counted sin hora del servicio usa la hora actual")
    void countedWithoutMeasuredAtUsesNow() {
        CameraMeasurement row = inProgress();
        givenInProgressRow(row, true);

        queue.complete(taken(), new Counted(2, null, 5, null, null), NOW);

        assertThat(row.getMeasuredAt()).isEqualTo(NOW);
    }

    @Test
    @DisplayName("Counted con el tramo ya cerrado se guarda igual")
    void countedIsKeptEvenIfTheSegmentClosedDuringTheCall() {
        CameraMeasurement row = inProgress();
        givenInProgressRow(row, true);

        queue.complete(taken(), new Counted(2, 2.0, 5, "m", NOW), SEGMENT_END.plusSeconds(30));

        assertThat(row.getStatus()).isEqualTo(MeasurementStatus.MEASURED);
    }

    @Test
    @DisplayName("Retryable con el tramo abierto vuelve a PENDING 5 minutos después, con un intento más y el motivo")
    void retryableInsideTheSegmentReschedules() {
        CameraMeasurement row = inProgress();
        givenInProgressRow(row, true);

        queue.complete(taken(), new Retryable(MeasurementFailure.NO_SIGNAL), NOW);

        assertThat(row.getStatus()).isEqualTo(MeasurementStatus.PENDING);
        assertThat(row.getAttempts()).isEqualTo(1);
        assertThat(row.getScheduledAt()).isEqualTo(NOW.plusSeconds(300));
        assertThat(row.getTakenAt()).isNull();
        assertThat(row.getFailure()).isEqualTo(MeasurementFailure.NO_SIGNAL);
    }

    @Test
    @DisplayName("Retryable con el tramo por cerrar queda LOST con el motivo del último fallo")
    void retryableWithoutRoomLeftIsLost() {
        CameraMeasurement row = row(7L, MeasurementStatus.IN_PROGRESS, NOW, NOW.plusSeconds(180));
        givenInProgressRow(row, true);

        queue.complete(taken(), new Retryable(MeasurementFailure.COUNT_FAILED), NOW);

        assertThat(row.getStatus()).isEqualTo(MeasurementStatus.LOST);
        assertThat(row.getFailure()).isEqualTo(MeasurementFailure.COUNT_FAILED);
        assertThat(row.getAttempts()).isEqualTo(1);
    }

    @Test
    @DisplayName("Permanent queda LOST en el acto sin gastar intento")
    void permanentIsLostRightAway() {
        CameraMeasurement row = inProgress();
        givenInProgressRow(row, true);

        queue.complete(taken(), new Permanent(MeasurementFailure.INVALID_URL), NOW);

        assertThat(row.getStatus()).isEqualTo(MeasurementStatus.LOST);
        assertThat(row.getFailure()).isEqualTo(MeasurementFailure.INVALID_URL);
        assertThat(row.getAttempts()).isZero();
    }

    @Test
    @DisplayName("ServiceDown vuelve a PENDING sin sumar intentos y sin cambiar la hora programada")
    void serviceDownReleasesWithoutSpendingAnAttempt() {
        CameraMeasurement row = inProgress();
        givenInProgressRow(row, true);

        queue.complete(taken(), new ServiceDown(), NOW);

        assertThat(row.getStatus()).isEqualTo(MeasurementStatus.PENDING);
        assertThat(row.getAttempts()).isZero();
        assertThat(row.getTakenAt()).isNull();
        assertThat(row.getScheduledAt()).isEqualTo(NOW);
    }

    @Test
    @DisplayName("complete con el validador en falso descarta la fila y no guarda el resultado")
    void staleTargetDiscardsTheResult() {
        CameraMeasurement row = inProgress();
        givenInProgressRow(row, false);

        queue.complete(taken(), new Counted(9, 9.0, 5, "m", NOW), NOW);

        assertThat(row.getStatus()).isEqualTo(MeasurementStatus.DISCARDED);
        assertThat(row.getCount()).isNull();
    }

    @Test
    @DisplayName("takeNext toma el lock y vence los tramos cerrados antes de buscar la próxima")
    void takeNextExpiresClosedSegmentsFirst() {
        CameraMeasurement closed = row(1L, MeasurementStatus.PENDING, null, NOW.minusSeconds(1));
        when(measurementRepository.findByStatusAndSegmentEndLessThanEqual(MeasurementStatus.PENDING, NOW))
                .thenReturn(List.of(closed));
        when(measurementRepository.findNextDueForUpdate(NOW)).thenReturn(Optional.empty());

        TakeResult result = queue.takeNext(NOW);

        assertThat(result).isInstanceOf(Empty.class);
        assertThat(closed.getStatus()).isEqualTo(MeasurementStatus.LOST);
        assertThat(closed.getFailure()).isEqualTo(MeasurementFailure.EXPIRED);
        InOrder order = inOrder(measurementRepository);
        order.verify(measurementRepository).lockPlanning();
        order.verify(measurementRepository).saveAllAndFlush(List.of(closed));
        order.verify(measurementRepository).findNextDueForUpdate(NOW);
    }

    @Test
    @DisplayName("una vencida que ya había fallado conserva su motivo en vez de EXPIRED")
    void expiredRowKeepsItsLastFailure() {
        CameraMeasurement closed = row(1L, MeasurementStatus.PENDING, null, NOW.minusSeconds(1));
        closed.retry(NOW.minusSeconds(10), MeasurementFailure.NO_SIGNAL);
        when(measurementRepository.findByStatusAndSegmentEndLessThanEqual(MeasurementStatus.PENDING, NOW))
                .thenReturn(List.of(closed));
        when(measurementRepository.findNextDueForUpdate(NOW)).thenReturn(Optional.empty());

        queue.takeNext(NOW);

        assertThat(closed.getStatus()).isEqualTo(MeasurementStatus.LOST);
        assertThat(closed.getFailure()).isEqualTo(MeasurementFailure.NO_SIGNAL);
    }

    @Test
    @DisplayName("takeNext descarta la no vigente y devuelve Skipped, sin tomar otra en la misma transacción")
    void takeNextSkipsStaleRow() {
        CameraMeasurement stale = row(1L, MeasurementStatus.PENDING, null, SEGMENT_END);
        when(measurementRepository.findNextDueForUpdate(NOW)).thenReturn(Optional.of(stale));
        when(validator.isCurrent(stale)).thenReturn(false);

        TakeResult result = queue.takeNext(NOW);

        assertThat(result).isInstanceOf(Skipped.class);
        assertThat(stale.getStatus()).isEqualTo(MeasurementStatus.DISCARDED);
        verify(measurementRepository, times(1)).findNextDueForUpdate(NOW);
    }

    @Test
    @DisplayName("takeNext marca en curso la vigente y devuelve la URL cifrada")
    void takeNextTakesCurrentRow() {
        CameraMeasurement good = row(2L, MeasurementStatus.PENDING, null, SEGMENT_END);
        when(measurementRepository.findNextDueForUpdate(NOW)).thenReturn(Optional.of(good));
        when(validator.isCurrent(good)).thenReturn(true);
        when(cameraRepository.findById(5L)).thenReturn(Optional.of(ClassroomCamera.builder().classroomId(5L)
                .encryptedUrl(SECRET).maskedUrl("rtsp://***").build()));

        TakeResult result = queue.takeNext(NOW);

        assertThat(good.getStatus()).isEqualTo(MeasurementStatus.IN_PROGRESS);
        assertThat(good.getTakenAt()).isEqualTo(NOW);
        assertThat(result).isInstanceOfSatisfying(Taken.class, taken -> {
            assertThat(taken.measurement().id()).isEqualTo(2L);
            assertThat(taken.measurement().encryptedUrl()).isEqualTo(SECRET);
        });
    }

    @Test
    @DisplayName("releaseExpiredLeases devuelve a PENDING las tomas viejas y suma un intento")
    void expiredLeasesGoBackToPendingWithAnAttempt() {
        CameraMeasurement row = inProgress();
        when(measurementRepository.findByStatusAndTakenAtBefore(MeasurementStatus.IN_PROGRESS, NOW))
                .thenReturn(List.of(row));

        int released = queue.releaseExpiredLeases(NOW);

        verify(measurementRepository).lockPlanning();
        assertThat(released).isEqualTo(1);
        assertThat(row.getStatus()).isEqualTo(MeasurementStatus.PENDING);
        assertThat(row.getAttempts()).isEqualTo(1);
        assertThat(row.getTakenAt()).isNull();
    }

    @Test
    @DisplayName("el toString de TakenMeasurement no contiene la URL cifrada")
    void takenMeasurementToStringHidesTheUrl() {
        assertThat(taken().toString()).doesNotContain(SECRET).doesNotContain("clave-secreta");
    }
}
