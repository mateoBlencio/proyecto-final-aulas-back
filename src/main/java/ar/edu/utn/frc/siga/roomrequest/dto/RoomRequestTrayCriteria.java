package ar.edu.utn.frc.siga.roomrequest.dto;

import ar.edu.utn.frc.siga.roomrequest.model.ClosureReason;
import ar.edu.utn.frc.siga.roomrequest.model.ItemOccurrence;
import ar.edu.utn.frc.siga.roomrequest.model.RoomRequestTab;

public record RoomRequestTrayCriteria(RoomRequestTab tab, String q, ItemOccurrence occurrence,
                                      ClosureReason closureReason, Boolean seen) {

    public static final RoomRequestTrayCriteria NONE = new RoomRequestTrayCriteria(null, null, null, null, null);

    public RoomRequestTrayCriteria withTab(RoomRequestTab newTab) {
        return new RoomRequestTrayCriteria(newTab, q, occurrence, closureReason, seen);
    }
}
