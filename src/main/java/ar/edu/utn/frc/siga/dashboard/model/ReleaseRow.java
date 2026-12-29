package ar.edu.utn.frc.siga.dashboard.model;

import java.time.LocalDate;

public record ReleaseRow(String reason, LocalDate date, long minutes, long reusedMinutes) {
}
