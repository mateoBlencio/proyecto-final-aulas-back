package ar.edu.utn.frc.siga.roomrequest.service;

import ar.edu.utn.frc.siga.roomrequest.dto.request.MarkItemsSeenRequestDto;
import ar.edu.utn.frc.siga.roomrequest.dto.response.RoomRequestTraySummaryDto;
import ar.edu.utn.frc.siga.roomrequest.dto.RoomRequestItemFilter;
import ar.edu.utn.frc.siga.roomrequest.dto.request.CreateRoomRequestDto;
import ar.edu.utn.frc.siga.roomrequest.dto.response.RoomRequestItemDetailDto;
import ar.edu.utn.frc.siga.roomrequest.dto.response.RoomRequestItemRowDto;
import ar.edu.utn.frc.siga.roomrequest.dto.response.RoomRequestItemStatusCountDto;
import ar.edu.utn.frc.siga.roomrequest.dto.response.RoomRequestResponseDto;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.util.List;

public interface RoomRequestService {

    RoomRequestResponseDto create(CreateRoomRequestDto dto);

    Page<RoomRequestItemRowDto> findItems(RoomRequestItemFilter filter, Pageable pageable, String actorEmail);

    List<RoomRequestItemStatusCountDto> countItemsByStatus(boolean includePast, Boolean requiresSpecialAssignment,
            Boolean partiallyResolved, String actorEmail);

    RoomRequestTraySummaryDto summarize(RoomRequestItemFilter filter, String actorEmail);

    /** Marks as seen the given items, or every item of the tab, among those the user can see. */
    void markSeen(MarkItemsSeenRequestDto dto, String actorEmail);

    RoomRequestItemDetailDto findItemById(Long itemId, String actorEmail);
}
