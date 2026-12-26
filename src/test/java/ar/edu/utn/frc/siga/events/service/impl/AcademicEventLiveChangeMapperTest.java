package ar.edu.utn.frc.siga.events.service.impl;

import static org.assertj.core.api.Assertions.assertThat;

import ar.edu.utn.frc.siga.common.realtime.LiveChange;
import ar.edu.utn.frc.siga.common.realtime.LiveChangeMapper.PreviousState;
import ar.edu.utn.frc.siga.common.realtime.LiveTopic;
import ar.edu.utn.frc.siga.events.model.RecurringEvent;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("AcademicEventLiveChangeMapper")
class AcademicEventLiveChangeMapperTest {

    private static final LiveChange NOTICE = LiveChange.unscoped(LiveTopic.ALLOCATIONS);

    private final AcademicEventLiveChangeMapper mapper = new AcademicEventLiveChangeMapper();
    private final RecurringEvent event = RecurringEvent.builder()
            .enrolled(30).startTime(LocalTime.of(8, 0)).duration(Duration.ofMinutes(90)).subjectId(1L).commissionId(2L)
            .dayOfWeek(DayOfWeek.MONDAY).startDate(LocalDate.of(2027, 3, 1)).endDate(LocalDate.of(2027, 6, 28)).build();

    private PreviousState stateBefore(String property, Object value) {
        Map<String, Object> state = new HashMap<>(Map.of("enrolled", 30, "startTime", LocalTime.of(8, 0),
                "duration", Duration.ofMinutes(90), "subjectId", 1L, "commissionId", 2L, "sigaEnabled", true,
                "dayOfWeek", DayOfWeek.MONDAY, "startDate", LocalDate.of(2027, 3, 1),
                "endDate", LocalDate.of(2027, 6, 28)));
        state.put(property, value);
        return state::get;
    }

    @Test
    @DisplayName("una sincronización que solo renueva la marca de sincronizado no avisa")
    void syncStampAloneDoesNotNotify() {
        assertThat(mapper.map(event, stateBefore("syncedAt", null))).isNull();
    }

    @Test
    @DisplayName("un alta, una modificación visible o un estado anterior desconocido avisan a todos")
    void visibleChangesNotify() {
        assertThat(mapper.map(event, PreviousState.NONE)).isEqualTo(NOTICE);
        assertThat(mapper.map(event, null)).isEqualTo(NOTICE);
        assertThat(mapper.map(event, stateBefore("enrolled", 29))).isEqualTo(NOTICE);
        assertThat(mapper.map(event, stateBefore("dayOfWeek", DayOfWeek.FRIDAY))).isEqualTo(NOTICE);
        assertThat(mapper.map(event, stateBefore("sigaEnabled", false))).isEqualTo(NOTICE);
    }
}
