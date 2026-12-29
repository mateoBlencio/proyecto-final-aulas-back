package ar.edu.utn.frc.siga.buildingactivity.dto.response;

import ar.edu.utn.frc.siga.audit.AuditUser;
import ar.edu.utn.frc.siga.common.dto.AvatarDto;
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
        @Schema(description = "Materia de la clase, o el tipo de evento si no tiene materia. Null cuando eventLabel es null.")
        String subjectName,
        @Schema(description = "Código de curso de la comisión. Null si la clase no tiene comisión.")
        String commissionCode,
        @Schema(description = "Parcial, Trabajo práctico, Examen final, Conferencia o Evento. Null en una clase de cursada.")
        String eventKind,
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
        @Schema(description = "Id del usuario que hizo el movimiento. Null si el actor es el sistema o ya no existe como usuario.")
        Long actorId,
        @Schema(description = "Versión de la foto de perfil de quien hizo el movimiento. Null si no tiene foto.")
        Long photoVersion,
        @Schema(description = "Avatar de quien hizo el movimiento.")
        AvatarDto avatar,
        Instant occurredAt,
        boolean seen,
        RoomRequestItemRef roomRequestItem) {

    public record BuildingRef(Long id, String name) {
    }

    public BuildingActivityDto withActor(AuditUser user) {
        return new BuildingActivityDto(id, activityId, type, building, eventLabel, subjectName,
                commissionCode, eventKind, date, startTime, endTime, lastDate,
                classCount, fromClassroom, toClassroom, source, reason, actor, user.fullName(), user.id(), user.photoVersion(),
                user.avatar(), occurredAt, seen, roomRequestItem);
    }
}
