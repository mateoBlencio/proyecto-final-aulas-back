package ar.edu.utn.frc.siga.buildingactivity.service;

import ar.edu.utn.frc.siga.buildingactivity.dto.BuildingActivityCriteria;
import ar.edu.utn.frc.siga.buildingactivity.dto.request.MarkSeenRequestDto;
import ar.edu.utn.frc.siga.buildingactivity.dto.response.BuildingActivityDto;
import ar.edu.utn.frc.siga.buildingactivity.dto.response.UnseenCountDto;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

public interface BuildingActivityService {

    /** Dentro del alcance del usuario; {@code buildingId} fuera de alcance da 403. El orden lo fija la pestaña. */
    Page<BuildingActivityDto> find(String user, BuildingActivityCriteria criteria, Pageable pageable);

    UnseenCountDto countUnseen(String user);

    /** Un id fuera de alcance o inexistente se ignora. */
    void markSeen(String user, MarkSeenRequestDto request);
}
