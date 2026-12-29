package ar.edu.utn.frc.siga.dashboard.dto.response;

import ar.edu.utn.frc.siga.dashboard.model.DashboardPeriodType;
import ar.edu.utn.frc.siga.dashboard.model.ResolvedPeriod;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalDate;

@Schema(description = "Período resuelto. to es el último día medido y end el último del período")
public record DashboardPeriodRangeDto(
        DashboardPeriodType type, Integer year, Integer semester, Integer years,
        LocalDate from, LocalDate to, LocalDate end, boolean partial) {

    public static DashboardPeriodRangeDto of(ResolvedPeriod p) {
        return new DashboardPeriodRangeDto(p.type(), p.year(), p.semester(), p.years(), p.from(), p.to(),
                p.periodEnd(), p.partial());
    }
}
