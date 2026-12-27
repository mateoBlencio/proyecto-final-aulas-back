package ar.edu.utn.frc.siga.allocation.service;

import ar.edu.utn.frc.siga.allocation.dto.OccurrenceBoardFilter;
import ar.edu.utn.frc.siga.allocation.dto.response.OccurrenceBoardEventDto;
import ar.edu.utn.frc.siga.allocation.dto.response.OccurrenceBoardGroupsDto;
import ar.edu.utn.frc.siga.allocation.dto.response.SpecialtyEventCountDto;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.modulith.NamedInterface;

import java.util.List;

@NamedInterface("api")
public interface OccurrenceBoardService {

    Page<OccurrenceBoardEventDto> findBoard(OccurrenceBoardFilter filter, Pageable pageable);

    /** Events per date of their next class, or of their next class without a room when only UNALLOCATED is asked. */
    OccurrenceBoardGroupsDto countByDateGroup(OccurrenceBoardFilter filter);

    List<SpecialtyEventCountDto> countBySpecialty(OccurrenceBoardFilter filter);

    void invalidateCache();
}
