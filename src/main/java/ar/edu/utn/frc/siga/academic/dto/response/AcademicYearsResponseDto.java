package ar.edu.utn.frc.siga.academic.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalDate;
import java.util.List;

public record AcademicYearsResponseDto(
        @Schema(description = "El último año académico que ya empezó. Null si no empezó ninguno.")
        Integer currentYear,
        List<AcademicYearResponseDto> years,
        NextYearDto nextYear
) {

    public record NextYearDto(
            int year,
            @Schema(description = "true si ya tiene los tres períodos.")
            boolean loaded,
            @Schema(description = "Cuerpo sugerido para cargarlo. Null si ya está cargado.")
            DefaultsDto defaults) {
    }

    /** The current year moved 52 weeks, which keeps the weekdays; the recess is null when the current year has none. */
    public record DefaultsDto(int year, LocalDate startDate, LocalDate endDate, LocalDate recessStart, LocalDate recessEnd) {
    }
}
