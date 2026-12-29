package ar.edu.utn.frc.siga.buildingactivity.model;

import java.time.LocalDate;
import java.time.LocalTime;

/** The request as it was when it was taken over; stored as JSON in {@code actividad_edificio.solicitud}. */
public record TakenOverItem(Long id, String status, String teacherName, String eventLabel, LocalDate date,
                            LocalTime startTime, LocalTime endTime, ClassroomRef fromClassroom,
                            ClassroomRef toClassroom) {
}
