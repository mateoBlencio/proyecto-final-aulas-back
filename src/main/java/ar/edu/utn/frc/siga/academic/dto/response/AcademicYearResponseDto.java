package ar.edu.utn.frc.siga.academic.dto.response;

import ar.edu.utn.frc.siga.academic.model.AcademicYearStatus;
import ar.edu.utn.frc.siga.academic.model.ExcludedDay;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

public record AcademicYearResponseDto(
        int year,
        AcademicYearStatus status,
        @Schema(description = "false si le falta alguno de los tres períodos (anual, 1.º y 2.º cuatrimestre).")
        boolean complete,
        List<PeriodDto> periods
) {

    public record PeriodDto(
            AcademicPeriodResponseDto period,
            @Schema(description = "false si el inicio ya pasó.")
            boolean startEditable,
            @Schema(description = "Feriados y receso de lunes a sábado dentro del período.")
            List<ExcludedDay> excludedDays) {
    }
}
