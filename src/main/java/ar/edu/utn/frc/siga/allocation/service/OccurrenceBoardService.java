package ar.edu.utn.frc.siga.allocation.service;

import ar.edu.utn.frc.siga.allocation.dto.response.OccurrenceBoardEventDto;
import ar.edu.utn.frc.siga.allocation.dto.response.OccurrenceBoardGroupsDto;
import ar.edu.utn.frc.siga.allocation.dto.response.SpecialtyUnallocatedCountDto;
import ar.edu.utn.frc.siga.allocation.model.OccurrenceIssueType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.modulith.NamedInterface;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;

@NamedInterface("api")
public interface OccurrenceBoardService {

    Page<OccurrenceBoardEventDto> findBoard(LocalDate from, LocalDate to, boolean onlyFuture,
                                            Set<OccurrenceIssueType> issues, String q, DayOfWeek dayOfWeek,
                                            String specialty, Integer minRoomChanges, Pageable pageable);

    /** Events per date of their next class, or of their next class without a room when only UNALLOCATED is asked. */
    OccurrenceBoardGroupsDto countByDateGroup(LocalDate from, LocalDate to, boolean onlyFuture,
                                              Set<OccurrenceIssueType> issues, String q, DayOfWeek dayOfWeek,
                                              String specialty, Integer minRoomChanges);

    List<SpecialtyUnallocatedCountDto> countUnallocatedBySpecialty(LocalDate from, LocalDate to, boolean onlyFuture,
                                                                   String q, DayOfWeek dayOfWeek);

    void invalidateCache();
}
