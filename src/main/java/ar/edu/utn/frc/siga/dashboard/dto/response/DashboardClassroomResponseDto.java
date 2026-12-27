package ar.edu.utn.frc.siga.dashboard.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;

@Schema(description = "Ocupación de un aula por día de la semana y sus clases")
public record DashboardClassroomResponseDto(
        DashboardPeriodRangeDto period, Long id, Integer roomNumber, Integer capacity,
        List<WeekdayOccupancyDto> occupancyByWeekday,
        int classCount, List<ClassroomClassDto> classes) {

    public record WeekdayOccupancyDto(DayOfWeek dayOfWeek, Double percent) {
    }

    public record ClassroomClassDto(
            Long eventId, String label, DayOfWeek dayOfWeek, LocalTime startTime, LocalTime endTime, int enrolled,
            @Schema(description = "Solo en un evento de fecha única") LocalDate date) {
    }
}
