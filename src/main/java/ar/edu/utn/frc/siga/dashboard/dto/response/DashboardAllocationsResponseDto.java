package ar.edu.utn.frc.siga.dashboard.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalDate;
import java.util.List;

@Schema(description = "Pestaña Asignaciones del tablero")
public record DashboardAllocationsResponseDto(
        DashboardPeriodRangeDto period, Long buildingId,
        @Schema(description = "Siete días desde hoy; no depende del período") NextDaysDto week,
        AllocationStatusSeriesDto status, RoomChangesDto roomChanges, List<ReleasedHoursDto> releases) {

    public record NextDaysDto(LocalDate from, LocalDate to, int availableDays, List<NextDayDto> days) {
    }

    public record NextDayDto(
            LocalDate date, boolean excluded, Long unallocated, int overcrowded, int overlapping, int roomRequests) {
    }

    public enum Granularity {
        WEEK,
        MONTH,
        YEAR
    }

    public record AllocationStatusSeriesDto(
            Granularity granularity, List<AllocationStatusBucketDto> buckets, AllocationStatusTotalDto total) {
    }

    @Schema(description = "Un tramo que no empezó trae future en true y los valores en null")
    public record AllocationStatusBucketDto(
            String key, LocalDate from, LocalDate to, boolean future, boolean partial,
            Integer allocated, Integer adequate, Integer underused, Integer overcrowded, Integer overlapping,
            Long unallocated, Double adequatePercent, Double underusedPercent, Double overcrowdedPercent,
            Double overlappingPercent, Double unallocatedPercent) {
    }

    public record AllocationStatusTotalDto(
            int allocated, int adequate, int underused, int overcrowded, int overlapping, Long unallocated,
            Double adequatePercent, Double underusedPercent, Double overcrowdedPercent,
            Double overlappingPercent, Double unallocatedPercent) {
    }

    public record RoomChangesDto(
            int total, int classes,
            @Schema(description = "null si el historial cubre el período; si no, desde cuándo hay datos") LocalDate since,
            List<RoomChangeBucketDto> buckets, List<RoomChangeDistributionDto> distribution,
            List<RoomChangeTopDto> top) {
    }

    @Schema(description = "Valores en null si el tramo es futuro o anterior a since")
    public record RoomChangeBucketDto(String key, Integer total, Integer administrator, Integer assistant) {
    }

    @Schema(description = "times 4 es cuatro o más")
    public record RoomChangeDistributionDto(int times, int changedClasses, int requestedClasses) {
    }

    public record RoomChangeTopDto(Long eventId, String subject, String course, int changes, int requests) {
    }

    public enum ReleasedHoursReason {
        VIRTUAL_CLASS,
        CANCELLED,
        OTHER
    }

    public record ReleasedHoursDto(ReleasedHoursReason reason, double hours, double reusedHours) {
    }
}
