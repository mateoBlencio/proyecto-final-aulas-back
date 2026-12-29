package ar.edu.utn.frc.siga.occupancy.service.impl;

import ar.edu.utn.frc.siga.cameracount.dto.response.CameraCountResponseDto;
import ar.edu.utn.frc.siga.cameracount.exception.CameraCountFailedException;
import ar.edu.utn.frc.siga.cameracount.exception.CameraCountUnauthorizedException;
import ar.edu.utn.frc.siga.cameracount.exception.CameraCountUnavailableException;
import ar.edu.utn.frc.siga.cameracount.exception.InvalidCameraUrlException;
import ar.edu.utn.frc.siga.cameracount.service.CameraCountService;
import ar.edu.utn.frc.siga.occupancy.config.OccupancyProperties;
import ar.edu.utn.frc.siga.occupancy.model.MeasurementFailure;
import ar.edu.utn.frc.siga.occupancy.service.impl.MeasurementOutcome.Counted;
import ar.edu.utn.frc.siga.occupancy.service.impl.MeasurementOutcome.Permanent;
import ar.edu.utn.frc.siga.occupancy.service.impl.MeasurementOutcome.Retryable;
import ar.edu.utn.frc.siga.occupancy.service.impl.MeasurementOutcome.ServiceDown;
import ar.edu.utn.frc.siga.occupancy.service.impl.MeasurementQueue.TakenMeasurement;
import ar.edu.utn.frc.siga.settings.api.SettingsReader;
import ar.edu.utn.frc.siga.settings.model.SettingKey;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

/**
 * Toma las mediciones vencidas de a una. Sin transacción propia: la llamada HTTP al servicio de conteo
 * nunca ocurre dentro de una.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class MeasurementWorker {

    private final MeasurementQueue queue;
    private final CameraUrlCipher cipher;
    private final CameraCountService cameraCountService;
    private final SettingsReader settingsReader;
    private final OccupancyProperties properties;
    private final Clock clock;

    // La pausa vive en esta instancia: hay una por entorno.
    private volatile Instant pausedUntil = Instant.MIN;

    public void runCycle() {
        Instant start = clock.instant();
        if (start.isBefore(pausedUntil)) {
            return;
        }
        queue.releaseExpiredLeases(start.minus(properties.getWorker().getLease()));
        Optional<TakenMeasurement> next = queue.takeNext(clock.instant());
        while (next.isPresent()) {
            TakenMeasurement taken = next.get();
            boolean paused = measure(taken);
            if (paused) {
                return;
            }
            next = queue.takeNext(clock.instant());
        }
    }

    /** Devuelve true si el worker quedó en pausa y hay que cortar el ciclo. */
    private boolean measure(TakenMeasurement taken) {
        String url;
        try {
            url = cipher.decrypt(taken.classroomId(), taken.encryptedUrl());
        } catch (IllegalStateException e) {
            log.warn("No se pudo descifrar la URL de la cámara del aula {}", taken.classroomId());
            queue.complete(taken, new Permanent(MeasurementFailure.URL_UNREADABLE), clock.instant());
            return false;
        }
        MeasurementOutcome outcome;
        boolean paused = false;
        try {
            int samples = settingsReader.getInt(SettingKey.OCCUPANCY_MEASUREMENT_SAMPLES);
            outcome = toOutcome(cameraCountService.count(url, samples, String.valueOf(taken.id())));
        } catch (CameraCountUnauthorizedException e) {
            log.error("El servicio de conteo rechazó la API key: el worker de mediciones se pausa");
            pause(properties.getWorker().getUnauthorizedPause());
            outcome = new ServiceDown();
            paused = true;
        } catch (CameraCountUnavailableException e) {
            Duration pause = unavailablePause(e);
            log.warn("Servicio de conteo no disponible: el worker de mediciones se pausa {} s", pause.toSeconds());
            pause(pause);
            outcome = new ServiceDown();
            paused = true;
        } catch (InvalidCameraUrlException e) {
            log.warn("El servicio de conteo rechazó la URL de la cámara del aula {}", taken.classroomId());
            outcome = new Permanent(MeasurementFailure.INVALID_URL);
        } catch (CameraCountFailedException e) {
            log.warn("Falló el conteo de la medición {}: {}", taken.id(), e.getMessage());
            outcome = new Retryable(MeasurementFailure.COUNT_FAILED);
        } catch (RuntimeException e) {
            log.warn("Falló el conteo de la medición {}: {}", taken.id(), e.getClass().getSimpleName());
            outcome = new Retryable(MeasurementFailure.COUNT_FAILED);
        }
        Instant now = clock.instant();
        queue.complete(taken, outcome, now);
        if (outcome instanceof Counted counted) {
            log.info("Medición {} del aula {}: {} personas, atraso de {} s", taken.id(), taken.classroomId(),
                    counted.people(), Duration.between(taken.scheduledAt(), taken.takenAt()).toSeconds());
        }
        return paused;
    }

    private MeasurementOutcome toOutcome(CameraCountResponseDto response) {
        return switch (response.status()) {
            case OK -> response.people() == null
                    ? new Retryable(MeasurementFailure.COUNT_FAILED)
                    : new Counted(response.people(), response.estimate(), response.samplesOk(), response.model(),
                            response.measuredAt());
            case NO_SIGNAL -> new Retryable(MeasurementFailure.NO_SIGNAL);
        };
    }

    private Duration unavailablePause(CameraCountUnavailableException e) {
        Duration minimum = properties.getWorker().getUnavailablePause();
        String retryAfter = e.getHeaders().get("Retry-After");
        if (retryAfter == null) {
            return minimum;
        }
        try {
            Duration requested = Duration.ofSeconds(Long.parseLong(retryAfter.trim()));
            return requested.compareTo(minimum) > 0 ? requested : minimum;
        } catch (NumberFormatException ignored) {
            return minimum;
        }
    }

    private void pause(Duration duration) {
        pausedUntil = clock.instant().plus(duration);
    }
}
