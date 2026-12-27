package ar.edu.utn.frc.siga.dashboard.model;

import java.time.LocalDate;

/** What a dashboard tab was asked for: the period, as in {@code /dashboard/period}, and optionally one building. */
public record DashboardSelection(
        DashboardPeriodType type, Integer year, Integer semester, Integer years, LocalDate weekOf, Long buildingId) {
}
