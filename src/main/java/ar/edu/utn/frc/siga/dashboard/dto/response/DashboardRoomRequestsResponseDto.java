package ar.edu.utn.frc.siga.dashboard.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

@Schema(description = "Pestaña Solicitudes del tablero: los pedidos recibidos en el período, como están hoy")
public record DashboardRoomRequestsResponseDto(
        DashboardPeriodRangeDto period, Long buildingId,
        int received, int pending, int closed,
        List<RequestStatusCountDto> byStatus,
        ResolutionTimeDto resolution,
        ProposalAnswersDto answers,
        List<RequestTypeCountDto> byType,
        List<RequestBuildingCountDto> byBuilding,
        RequestRoutingDto routing,
        List<ClosedRequestsYearDto> byYear) {

    @Schema(description = "status es un estado del pedido, o EXPIRED si lo canceló el sistema por vencido")
    public record RequestStatusCountDto(String status, int count) {
    }

    @Schema(description = "Días corridos; averageDaysToNotify más averageDaysToAnswer da averageDays")
    public record ResolutionTimeDto(
            int count, Double averageDays, Double averageDaysToNotify, Double averageDaysToAnswer) {
    }

    public record ProposalAnswersDto(int total, int acceptedByDeadline, int confirmed, int reopened) {
    }

    public record RequestTypeCountDto(String type, int received, Double averageDays) {
    }

    public record RequestBuildingCountDto(
            Long buildingId, Integer code, String name, int pending, Long oldestPendingDays, int resolved, int expired) {
    }

    public record RequestRoutingDto(int derived, int returned, int takenOver) {
    }

    public record ClosedRequestsYearDto(int year, long resolved, long expired) {
    }
}
