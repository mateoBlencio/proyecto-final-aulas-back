package ar.edu.utn.frc.siga.dashboard.model;

import java.time.Instant;

/** A room request item, with the single building the dashboard counts it in (null while nobody derived it). */
public record RoomRequestRow(
        Long itemId, String type, String status, Long buildingId, Long eventId,
        Instant createdAt, Instant notifiedAt, Instant acceptedAt) {
}
