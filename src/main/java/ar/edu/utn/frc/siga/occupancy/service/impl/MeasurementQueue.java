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
import ar.edu.utn.frc.siga.occupancy.service.impl.MeasurementOutcome.Unavailable;
import ar.edu.utn.frc.siga.settings.api.SettingsReader;
import ar.edu.utn.frc.siga.settings.model.SettingKey;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;

/**
 * Los puntos transaccionales de la toma, separados del worker para que la llamada HTTP quede fuera de toda
 * transacción.
 */
@Slf4j
@Component
@RequiredArgsConstructor
class MeasurementQueue {

    record TakenMeasurement(Long id, Long classroomId, Instant takenAt, Instant scheduledAt, String encryptedUrl,
                            boolean lastCallUnavailable) {

        @Override
        public String toString() {
            return "TakenMeasurement[id=" + id + ", classroomId=" + classroomId + ", takenAt=" + takenAt + "]";
        }
    }

    sealed interface TakeResult permits Taken, Skipped, Empty {}

    record Taken(TakenMeasurement measurement) implements TakeResult {}

    record Skipped() implements TakeResult {}

    record Empty() implements TakeResult {}

    private final CameraMeasurementRepository measurementRepository;
    private final ClassroomCameraRepository cameraRepository;
    private final MeasurementTargetValidator validator;
    private final SettingsReader settingsReader;

    @Transactional
    int releaseExpiredLeases(Instant cutoff) {
        measurementRepository.lockPlanning();
        List<CameraMeasurement> expired = measurementRepository
                .findByStatusAndTakenAtBefore(MeasurementStatus.IN_PROGRESS, cutoff);
        expired.forEach(CameraMeasurement::releaseExpiredLease);
        measurementRepository.saveAll(expired);
        if (!expired.isEmpty()) {
            log.warn("Mediciones de cámara con la toma vencida devueltas a la cola: {}", expired.size());
        }
        return expired.size();
    }

    /** Una fila por transacción: el lock de planificación no queda tomado mientras se descartan varias. */
    @Transactional
    TakeResult takeNext(Instant now) {
        measurementRepository.lockPlanning();
        expireClosedSegments(now);
        Optional<CameraMeasurement> next = measurementRepository.findNextDueForUpdate(now);
        if (next.isEmpty()) {
            return new Empty();
        }
        CameraMeasurement measurement = next.get();
        Optional<ClassroomCamera> camera = validator.isCurrent(measurement)
                ? cameraRepository.findById(measurement.getClassroomId())
                : Optional.empty();
        if (camera.isEmpty()) {
            measurement.discard();
            measurementRepository.saveAndFlush(measurement);
            return new Skipped();
        }
        // Micros: el valor se compara después contra lo que devuelve la base.
        Instant takenAt = now.truncatedTo(ChronoUnit.MICROS);
        measurement.start(takenAt);
        measurementRepository.saveAndFlush(measurement);
        return new Taken(new TakenMeasurement(measurement.getId(), measurement.getClassroomId(), takenAt,
                measurement.getScheduledAt(), camera.get().getEncryptedUrl(),
                measurement.getFailure() == MeasurementFailure.SERVICE_UNAVAILABLE));
    }

    @Transactional
    void complete(TakenMeasurement taken, MeasurementOutcome outcome, Instant now) {
        measurementRepository.lockPlanning();
        Optional<CameraMeasurement> found = measurementRepository.findById(taken.id());
        if (found.isEmpty() || found.get().getStatus() != MeasurementStatus.IN_PROGRESS
                || !taken.takenAt().equals(found.get().getTakenAt())) {
            log.warn("Se descarta el resultado de la medición {}: otra pasada ya la tomó", taken.id());
            return;
        }
        CameraMeasurement measurement = found.get();
        if (!validator.isCurrent(measurement)) {
            measurement.discard();
        } else {
            apply(measurement, outcome, now);
        }
        measurementRepository.save(measurement);
    }

    private void apply(CameraMeasurement measurement, MeasurementOutcome outcome, Instant now) {
        switch (outcome) {
            case Counted counted -> measurement.measure(counted.people(), counted.estimate(), counted.samplesOk(),
                    counted.model(), counted.measuredAt() != null ? counted.measuredAt() : now);
            case Retryable retryable -> MeasurementDeadlines
                    .retryAt(measurement, now, settingsReader.getInt(SettingKey.OCCUPANCY_MEASUREMENT_RETRY_MINUTES))
                    .ifPresentOrElse(at -> measurement.retry(at, retryable.failure()),
                            () -> measurement.lose(retryable.failure()));
            case Permanent permanent -> measurement.lose(permanent.failure());
            case Unavailable ignored -> measurement.releaseUnavailable();
            case ServiceDown ignored -> measurement.release();
        }
    }

    private void expireClosedSegments(Instant now) {
        int closed = measurementRepository.expireClosedSegments(now);
        if (closed > 0) {
            log.info("Mediciones de cámara perdidas por tramo cerrado: {}", closed);
        }
    }
}
