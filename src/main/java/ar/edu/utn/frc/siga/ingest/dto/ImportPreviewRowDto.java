package ar.edu.utn.frc.siga.ingest.dto;

import java.time.DayOfWeek;
import java.time.LocalTime;

public record ImportPreviewRowDto(
        int row, String subject, String course, String commission, String classroom,
        DayOfWeek dayOfWeek, LocalTime startTime, LocalTime endTime, int enrolled
) {
}
