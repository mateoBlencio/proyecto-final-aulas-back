package ar.edu.utn.frc.siga.roomrequest.dto.response;

import ar.edu.utn.frc.siga.roomrequest.model.RoomRequestTab;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalDate;
import java.util.List;

public record RoomRequestTraySummaryDto(List<TabCount> tabs, List<Group> groups) {

    @Schema(name = "RoomRequestTabCountDto")
    public record TabCount(RoomRequestTab tab, long count, long unseen) {
    }

    @Schema(name = "RoomRequestGroupDto")
    public record Group(
            @Schema(description = "WITHIN_ALERT_DAYS, NEXT_TWO_WEEKS o LATER; en CLOSED, el mes (2026-10)")
            String key,
            LocalDate from, LocalDate to, long count) {
    }
}
