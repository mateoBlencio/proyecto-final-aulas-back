package ar.edu.utn.frc.siga.dashboard.service.impl;

import ar.edu.utn.frc.siga.academic.model.ExcludedDay;
import ar.edu.utn.frc.siga.academic.service.AcademicCalendar;
import ar.edu.utn.frc.siga.dashboard.model.Availability;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** Which days of a range count for the dashboard: Monday to Saturday, no holiday, no academic recess. */
@Component
@RequiredArgsConstructor
public class AvailabilityCalendar {

    private final AcademicCalendar academicCalendar;

    public Availability resolve(LocalDate from, LocalDate to) {
        List<ExcludedDay> excluded = academicCalendar.excludedDays(from, to);
        Set<LocalDate> excludedDates = excluded.stream().map(ExcludedDay::date).collect(Collectors.toSet());
        Set<LocalDate> available = from.isAfter(to) ? Set.of() : from.datesUntil(to.plusDays(1))
                .filter(day -> day.getDayOfWeek() != DayOfWeek.SUNDAY && !excludedDates.contains(day))
                .collect(Collectors.toSet());
        return new Availability(available, excluded);
    }
}
