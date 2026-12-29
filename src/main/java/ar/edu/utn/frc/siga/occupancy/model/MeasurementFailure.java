package ar.edu.utn.frc.siga.occupancy.model;

public enum MeasurementFailure {
    NO_SIGNAL,
    COUNT_FAILED,
    SERVICE_UNAVAILABLE,
    INVALID_URL,
    URL_UNREADABLE,
    EXPIRED;

    /** El fallo cuenta como un intento de medición: la cámara o el servicio respondieron mal. */
    boolean spendsAttempt() {
        return this == NO_SIGNAL || this == COUNT_FAILED || this == SERVICE_UNAVAILABLE;
    }
}
