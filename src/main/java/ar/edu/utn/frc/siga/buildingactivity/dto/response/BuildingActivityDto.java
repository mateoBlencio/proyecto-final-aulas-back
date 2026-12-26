package ar.edu.utn.frc.siga.buildingactivity.dto.response;

import ar.edu.utn.frc.siga.allocation.model.AllocationSource;
import ar.edu.utn.frc.siga.buildingactivity.model.BuildingActivityType;
import ar.edu.utn.frc.siga.buildingactivity.model.ClassroomRef;
import ar.edu.utn.frc.siga.buildingactivity.model.RoomRequestItemRef;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;

@Schema(description = "Un renglón de Movimientos: las clases de una operación con la misma materia, día, horario y aulas, o un pedido retomado.")
public record BuildingActivityDto(
        Long id,
        Long activityId,
        BuildingActivityType type,
        BuildingRef building,
        @Schema(description = "Null en los pedidos retomados antes de guardar este dato.")
        String eventLabel,
        @Schema(description = "En UPCOMING la próxima clase, en PAST la última, en TAKEN_OVER la del pedido (null en un cambio regular).")
        LocalDate date,
        LocalTime startTime,
        LocalTime endTime,
        LocalDate lastDate,
        @Schema(description = "En UPCOMING, las clases que quedan; en PAST, todas. 0 en TAKEN_OVER.")
        int classCount,
        @Schema(description = "Null si la clase no tenía aula.")
        ClassroomRef fromClassroom,
        @Schema(description = "Null si la clase quedó sin aula.")
        ClassroomRef toClassroom,
        AllocationSource source,
        String reason,
        String actor,
        @Schema(description = "Nombre y apellido de quien hizo el movimiento. Null si el actor es el sistema o ya no existe como usuario.")
        String actorFullName,
        Instant occurredAt,
        boolean seen,
        RoomRequestItemRef roomRequestItem) {

    public record BuildingRef(Long id, String name) {
    }

    public BuildingActivityDto withActorFullName(String fullName) {
        return new BuildingActivityDto(id, activityId, type, building, eventLabel, date, startTime, endTime, lastDate,
                classCount, fromClassroom, toClassroom, source, reason, actor, fullName, occurredAt, seen, roomRequestItem);
    }
}
