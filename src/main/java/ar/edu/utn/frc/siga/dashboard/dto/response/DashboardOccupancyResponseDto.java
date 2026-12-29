package ar.edu.utn.frc.siga.dashboard.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalDate;
import java.util.List;

@Schema(description = "Pestaña Aulas del tablero")
public record DashboardOccupancyResponseDto(
        DashboardPeriodRangeDto period, Long buildingId,
        OccupancySummaryDto summary,
        List<ExcludedDayResponseDto> excludedDays,
        List<HourPercentDto> hourlyProfile,
        @Schema(description = "null en LAST_YEARS o si el período anterior no tiene asignaciones")
        OccupancyComparisonDto comparison,
        List<BuildingOccupancyRowDto> buildings,
        @Schema(description = "Solo con un edificio elegido") List<ClassroomOccupancyRowDto> classrooms) {

    public record OccupancySummaryDto(
            Double occupancyPercent, double occupiedHours, double freeHours, double availableHours,
            int classrooms, int availableDays) {
    }

    public record HourPercentDto(int hour, Double percent) {
    }

    public enum ComparisonKind {
        PREVIOUS_PERIOD,
        CAMPUS
    }

    public record OccupancyComparisonDto(
            ComparisonKind kind, LocalDate from, LocalDate to, List<HourPercentDto> hourlyProfile) {
    }

    public record BuildingOccupancyRowDto(
            Long id, Integer code, String name, int classrooms,
            Double occupancyPercent, double freeHours, Double seatUsagePercent, int conflictClasses) {
    }

    public record ClassroomOccupancyRowDto(
            Long id, Integer roomNumber, Integer capacity,
            Double occupancyPercent, double freeHours, Double seatUsagePercent, int conflictClasses) {
    }
}
