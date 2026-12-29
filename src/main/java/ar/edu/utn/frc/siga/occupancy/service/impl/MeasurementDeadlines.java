package ar.edu.utn.frc.siga.occupancy.service.impl;

import ar.edu.utn.frc.siga.occupancy.model.CameraMeasurement;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Optional;

/** Regla de vencimiento de una medición: vale mientras siga abierto su tramo. */
final class MeasurementDeadlines {

    private MeasurementDeadlines() {}

    static boolean isClosed(CameraMeasurement measurement, Instant now) {
        return !now.isBefore(measurement.getSegmentEnd());
    }

    /** Próximo intento, o vacío si caería cuando el tramo ya cerró. */
    static Optional<Instant> retryAt(CameraMeasurement measurement, Instant now, int retryMinutes) {
        Instant at = now.plus(retryMinutes, ChronoUnit.MINUTES);
        return at.isBefore(measurement.getSegmentEnd()) ? Optional.of(at) : Optional.empty();
    }
}
