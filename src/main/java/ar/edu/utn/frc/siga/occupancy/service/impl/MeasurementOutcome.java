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

    /** Primer 503 de la medición: puede ser el servicio caído, vuelve a la cola sin gastar intento. */
    record Unavailable() implements MeasurementOutcome {}

    /** El servicio rechazó la API key: la medición vuelve a la cola sin gastar intento. */
    record ServiceDown() implements MeasurementOutcome {}
}
