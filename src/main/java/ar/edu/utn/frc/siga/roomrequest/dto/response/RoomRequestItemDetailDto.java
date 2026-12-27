package ar.edu.utn.frc.siga.roomrequest.dto.response;

import ar.edu.utn.frc.siga.roomrequest.model.ClosureReason;
import ar.edu.utn.frc.siga.roomrequest.validator.RoomRequestAccessControl;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

public record RoomRequestItemDetailDto(
        RoomRequestItemDetailHeaderDto request,
        RoomRequestItemResponseDto item,
        @Schema(description = "Acciones que el usuario autenticado puede ejecutar sobre el ítem según rol, estado y edificio derivado. Pista de UI: el back valida igual en cada endpoint.")
        List<RoomRequestAccessControl.Action> allowedActions,
        @Schema(description = "Pedidos activos de otra materia que se pisan con este parcial fuera de horario. Se calcula al leer; vacío si no hay.")
        List<OverlappingItemDto> overlappingItems,
        boolean occurred,
        ClosureReason closureReason,
        boolean seen,
        @Schema(description = "Fecha del pedido como en la bandeja: la propia o, en un cambio de cursada, la próxima clase.")
        LocalDate referenceDate,
        @Schema(description = "Cuándo se confirmaría solo si se notificara ahora. Null si ya se notificó, se cerró o su fecha pasó.")
        Instant estimatedAcceptanceDeadline,
        @Schema(description = "Todas las decisiones sobre el pedido, de la más vieja a la más nueva, según la auditoría.")
        List<RoomRequestDecisionDto> decisions
) {
    public RoomRequestItemDetailDto(RoomRequestItemDetailHeaderDto request, RoomRequestItemResponseDto item,
                                    List<RoomRequestAccessControl.Action> allowedActions,
                                    List<OverlappingItemDto> overlappingItems, boolean occurred,
                                    ClosureReason closureReason, boolean seen, LocalDate referenceDate) {
        this(request, item, allowedActions, overlappingItems, occurred, closureReason, seen, referenceDate, null, List.of());
    }

    public RoomRequestItemDetailDto(RoomRequestItemDetailHeaderDto request, RoomRequestItemResponseDto item,
                                    List<RoomRequestAccessControl.Action> allowedActions,
                                    List<OverlappingItemDto> overlappingItems) {
        this(request, item, allowedActions, overlappingItems, false, null, true, null);
    }

    public RoomRequestItemDetailDto with(Instant estimatedAcceptanceDeadline, List<RoomRequestDecisionDto> decisions) {
        return new RoomRequestItemDetailDto(request, item, allowedActions, overlappingItems, occurred, closureReason,
                seen, referenceDate, estimatedAcceptanceDeadline, decisions);
    }
}
