package ar.edu.utn.frc.siga.events.service.impl;

import ar.edu.utn.frc.siga.common.realtime.LiveChange;
import ar.edu.utn.frc.siga.common.realtime.LiveChangeMapper;
import ar.edu.utn.frc.siga.common.realtime.LiveTopic;
import ar.edu.utn.frc.siga.events.model.AcademicEvent;
import ar.edu.utn.frc.siga.events.model.RecurringEvent;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import org.springframework.stereotype.Component;

@Component
class AcademicEventLiveChangeMapper implements LiveChangeMapper<AcademicEvent> {

    @Override
    public Class<AcademicEvent> entityType() {
        return AcademicEvent.class;
    }

    @Override
    public LiveChange map(AcademicEvent current, PreviousState previous) {
        boolean update = previous != null && previous != PreviousState.NONE;
        if (update && current instanceof RecurringEvent recurring && onlySyncStampChanged(recurring, previous)) {
            return null;
        }
        return LiveChange.unscoped(LiveTopic.ALLOCATIONS);
    }

    private static boolean onlySyncStampChanged(RecurringEvent current, PreviousState previous) {
        return visibleState(current).entrySet().stream()
                .allMatch(field -> Objects.equals(field.getValue(), previous.get(field.getKey())));
    }

    private static Map<String, Object> visibleState(RecurringEvent event) {
        Map<String, Object> state = new HashMap<>();
        state.put("enrolled", event.getEnrolled());
        state.put("startTime", event.getStartTime());
        state.put("duration", event.getDuration());
        state.put("subjectId", event.getSubjectId());
        state.put("commissionId", event.getCommissionId());
        state.put("sigaEnabled", event.getSigaEnabled());
        state.put("dayOfWeek", event.getDayOfWeek());
        state.put("startDate", event.getStartDate());
        state.put("endDate", event.getEndDate());
        return state;
    }
}
