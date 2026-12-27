package ar.edu.utn.frc.siga.allocation.dto;

import ar.edu.utn.frc.siga.allocation.model.OccurrenceIssueType;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.Set;
import org.springframework.modulith.NamedInterface;

/**
 * {@code roomChangesFrom} and {@code roomChangesTo} are the dates of the room changes to count, not of the classes.
 */
@NamedInterface("api")
public record OccurrenceBoardFilter(
        LocalDate from,
        LocalDate to,
        boolean onlyFuture,
        Set<OccurrenceIssueType> issues,
        String q,
        DayOfWeek dayOfWeek,
        String specialty,
        Integer minRoomChanges,
        Long buildingId,
        LocalDate roomChangesFrom,
        LocalDate roomChangesTo
) {

    public OccurrenceBoardFilter {
        issues = issues == null ? Set.of() : Set.copyOf(issues);
    }

    public boolean onlyUnallocated() {
        return issues.equals(Set.of(OccurrenceIssueType.UNALLOCATED));
    }
}
