package ar.edu.utn.frc.siga.allocation.dto;

import ar.edu.utn.frc.siga.allocation.model.OccurrenceIssueType;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.Set;
import org.springframework.modulith.NamedInterface;

/**
 * An event matches any of {@code specialties}; empty means all. {@code roomChangesFrom} and {@code roomChangesTo} are the dates of the room changes to count, not of the classes.
 */
@NamedInterface("api")
public record OccurrenceBoardFilter(
        LocalDate from,
        LocalDate to,
        boolean onlyFuture,
        Set<OccurrenceIssueType> issues,
        String q,
        DayOfWeek dayOfWeek,
        Set<String> specialties,
        Integer minRoomChanges,
        Long buildingId,
        LocalDate roomChangesFrom,
        LocalDate roomChangesTo
) {

    public OccurrenceBoardFilter {
        issues = issues == null ? Set.of() : Set.copyOf(issues);
        specialties = specialties == null ? Set.of() : Set.copyOf(specialties);
    }

    public boolean onlyUnallocated() {
        return issues.equals(Set.of(OccurrenceIssueType.UNALLOCATED));
    }
}
