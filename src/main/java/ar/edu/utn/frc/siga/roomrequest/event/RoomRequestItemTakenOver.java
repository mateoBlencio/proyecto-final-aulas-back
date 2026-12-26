package ar.edu.utn.frc.siga.roomrequest.event;

import org.springframework.modulith.NamedInterface;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;

/**
 * Subsecretaría retomó un pedido derivado; {@code buildingId} es el edificio que lo perdió. La clase y las aulas son
 * las de ese momento: {@code date} es null en un cambio regular, {@code fromClassroomId} es el aula actual de la clase
 * y {@code toClassroomId} la asignada o propuesta.
 */
@NamedInterface("api")
public record RoomRequestItemTakenOver(String operationId, Long itemId, Long buildingId, String buildingName,
                                       String status, String teacherName, String reason, String actor,
                                       Instant occurredAt, String eventLabel, LocalDate date, LocalTime startTime,
                                       LocalTime endTime, Long fromClassroomId, Long toClassroomId) {
}
