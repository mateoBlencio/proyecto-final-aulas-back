package ar.edu.utn.frc.siga.dashboard.model;

import java.time.LocalDate;

/** One operation that moved one event from one room to another. */
public record RoomChangeRow(Long eventId, LocalDate date, boolean byAdministrator) {
}
