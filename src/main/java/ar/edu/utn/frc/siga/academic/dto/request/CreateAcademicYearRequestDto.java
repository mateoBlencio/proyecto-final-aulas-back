package ar.edu.utn.frc.siga.academic.dto.request;

import jakarta.validation.constraints.NotNull;
import java.time.LocalDate;

public record CreateAcademicYearRequestDto(
        @NotNull Integer year,
        @NotNull LocalDate startDate,
        @NotNull LocalDate endDate,
        @NotNull LocalDate recessStart,
        @NotNull LocalDate recessEnd
) {
}
