package ar.edu.utn.frc.siga.allocation.service.impl;

import java.util.Set;
import ar.edu.utn.frc.siga.academic.dto.response.CommissionResponseDto;
import ar.edu.utn.frc.siga.events.dto.response.AcademicEventResponseDto;
import ar.edu.utn.frc.siga.events.dto.response.RecurringEventResponseDto;
import ar.edu.utn.frc.siga.events.dto.response.UniqueEventResponseDto;

import java.text.Normalizer;
import java.time.DayOfWeek;

final class AcademicEventMatcher {

    private AcademicEventMatcher() {
    }

    static boolean matches(AcademicEventResponseDto event, String q, DayOfWeek dayOfWeek, String specialty) {
        return matches(event, q, dayOfWeek, specialty == null ? Set.of() : Set.of(specialty));
    }

    /** {@code specialties} empty means all. */
    static boolean matches(AcademicEventResponseDto event, String q, DayOfWeek dayOfWeek, Set<String> specialties) {
        if (dayOfWeek != null && UnallocatedConflictComparator.dayOf(event) != dayOfWeek) {
            return false;
        }
        var subject = event.subject();
        String specialtyName = specialtyOf(event);
        if (!specialties.isEmpty() && (specialtyName == null || !specialties.contains(specialtyName))) {
            return false;
        }
        if (q == null || q.isBlank()) {
            return true;
        }
        String needle = fold(q.strip());
        CommissionResponseDto commission = switch (event) {
            case RecurringEventResponseDto r -> r.commission();
            case UniqueEventResponseDto u -> u.commission();
        };
        return fold(subject == null ? null : subject.name()).contains(needle)
                || fold(specialtyName).contains(needle)
                || (commission != null && fold(commission.courseCode()).contains(needle));
    }

    static String specialtyOf(AcademicEventResponseDto event) {
        return event.subject() == null ? null : event.subject().studyPlan().specialty().name();
    }

    private static String fold(String value) {
        return value == null ? "" : Normalizer.normalize(value, Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "").toLowerCase();
    }
}
