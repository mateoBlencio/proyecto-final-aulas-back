package ar.edu.utn.frc.siga.allocation.dto.response;

import java.time.LocalDate;
import org.springframework.modulith.NamedInterface;

/**
 * Primera superposición entre un evento que se quiere asignar y otro. {@code otherInBatch}: el otro también está en
 * el lote, y la superposición es entre las dos asignaciones nuevas.
 */
@NamedInterface("api")
public record EventOverlapDto(Long eventId, Long classroomId, Long otherEventId, boolean otherInBatch, LocalDate date) {
}
