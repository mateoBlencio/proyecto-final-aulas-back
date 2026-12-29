package ar.edu.utn.frc.siga.occupancy.service.impl;

import ar.edu.utn.frc.siga.occupancy.model.MeasurementFailure;

import java.time.Instant;

sealed interface MeasurementOutcome {

    record Counted(int people, Double estimate, int samplesOk, String model, Instant measuredAt)
            implements MeasurementOutcome {}

    /** Falla pasajera de la cámara o del conteo: se reintenta mientras siga abierto el tramo. */
    record Retryable(MeasurementFailure failure) implements MeasurementOutcome {}

    /** Reintentar no lo arregla: la medición se pierde. */
    record Permanent(MeasurementFailure failure) implements MeasurementOutcome {}

    /** El servicio de conteo no está disponible: la medición vuelve a la cola sin gastar intento. */
    record ServiceDown() implements MeasurementOutcome {}
}
