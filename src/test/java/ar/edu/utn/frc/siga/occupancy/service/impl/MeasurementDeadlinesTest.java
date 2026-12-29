package ar.edu.utn.frc.siga.occupancy.service.impl;

import ar.edu.utn.frc.siga.occupancy.model.CameraMeasurement;
import ar.edu.utn.frc.siga.occupancy.model.MeasurementStatus;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("MeasurementDeadlines")
class MeasurementDeadlinesTest {

    private static final Instant SEGMENT_END = Instant.parse("2026-12-28T11:00:00Z");

    private static CameraMeasurement measurement() {
        return CameraMeasurement.builder().segmentEnd(SEGMENT_END).status(MeasurementStatus.PENDING).build();
    }

    @Test
    @DisplayName("el tramo está abierto hasta un instante antes de su fin y cerrado desde el fin")
    void segmentClosesAtItsEnd() {
        assertThat(MeasurementDeadlines.isClosed(measurement(), Instant.parse("2026-12-28T10:59:59Z"))).isFalse();
        assertThat(MeasurementDeadlines.isClosed(measurement(), SEGMENT_END)).isTrue();
        assertThat(MeasurementDeadlines.isClosed(measurement(), Instant.parse("2026-12-28T11:00:01Z"))).isTrue();
    }

    @Test
    @DisplayName("el reintento cae a now + N minutos si todavía es anterior al fin del tramo")
    void retryIsScheduledInsideTheSegment() {
        assertThat(MeasurementDeadlines.retryAt(measurement(), Instant.parse("2026-12-28T10:50:00Z"), 5))
                .contains(Instant.parse("2026-12-28T10:55:00Z"));
    }

    @Test
    @DisplayName("sin reintento si now + N minutos cae justo en el fin del tramo o después")
    void noRetryWhenItWouldFallOnOrAfterTheEnd() {
        assertThat(MeasurementDeadlines.retryAt(measurement(), Instant.parse("2026-12-28T10:55:00Z"), 5)).isEmpty();
        assertThat(MeasurementDeadlines.retryAt(measurement(), Instant.parse("2026-12-28T10:56:00Z"), 5)).isEmpty();
    }
}
