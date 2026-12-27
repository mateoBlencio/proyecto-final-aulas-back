package ar.edu.utn.frc.siga.roomrequest.dto.response;

import ar.edu.utn.frc.siga.audit.AuditUser;
import ar.edu.utn.frc.siga.roomrequest.model.RoomRequestDecisionKind;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;

public record RoomRequestDecisionDto(
        RoomRequestDecisionKind kind,
        Instant date,
        @Schema(description = "Null si la decisión fue automática o si el usuario ya no existe.")
        AuditUser author,
        @Schema(description = "true si la tomó el sistema: confirmación por plazo o vencimiento.")
        boolean automatic,
        @Schema(description = "Motivo escrito al decidir. Null si no se pidió o no se escribió.")
        String reason
) {
}
