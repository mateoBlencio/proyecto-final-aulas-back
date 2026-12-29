package ar.edu.utn.frc.siga.occupancy.service.impl;

import ar.edu.utn.frc.siga.occupancy.service.impl.MeasurementScheduleCalculator.MeasurementRules;
import ar.edu.utn.frc.siga.occupancy.service.impl.MeasurementScheduleCalculator.PlannedSlot;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.random.RandomGenerator;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("MeasurementScheduleCalculator")
class MeasurementScheduleCalculatorTest {

    private static final Instant START = Instant.parse("2026-12-28T11:00:00Z");
    private static final MeasurementRules RULES = new MeasurementRules(20, 120, 180);

    private enum Pick { LOW, HIGH }

    private static final class RecordingRandom implements RandomGenerator {

        private final Pick pick;
        private final List<Integer> bounds = new ArrayList<>();

        RecordingRandom(Pick pick) {
            this.pick = pick;
        }

        @Override
        public int nextInt(int bound) {
            bounds.add(bound);
            return pick == Pick.LOW ? 0 : bound - 1;
        }

        @Override
        public long nextLong() {
            throw new UnsupportedOperationException("el calculador solo debe usar nextInt(bound)");
        }
    }

    private static List<Long> minutesOf(List<PlannedSlot> slots) {
        return slots.stream().map(s -> ChronoUnit.MINUTES.between(START, s.scheduledAt())).toList();
    }

    @Test
    @DisplayName("D = 2N: una sola medición a la mitad, ventana de un punto y sin sortear")
    void classOfTwiceTheMarginIsMeasuredOnceInTheMiddle() {
        RecordingRandom random = new RecordingRandom(Pick.LOW);

        List<PlannedSlot> slots = MeasurementScheduleCalculator.plan(START, 40, RULES, random);

        assertThat(slots).hasSize(1);
        PlannedSlot slot = slots.getFirst();
        assertThat(slot.segment()).isEqualTo(1);
        assertThat(slot.segmentCount()).isEqualTo(1);
        assertThat(slot.scheduledAt()).isEqualTo(START.plus(20, ChronoUnit.MINUTES));
        assertThat(slot.windowStart()).isEqualTo(slot.scheduledAt());
        assertThat(slot.windowEnd()).isEqualTo(slot.scheduledAt());
        assertThat(random.bounds).isEmpty();
    }

    @Test
    @DisplayName("D < 2N: una sola medición a floor(D/2)")
    void classShorterThanTwiceTheMarginUsesFloorOfHalf() {
        List<PlannedSlot> slots = MeasurementScheduleCalculator.plan(START, 25, RULES, new RecordingRandom(Pick.LOW));

        assertThat(minutesOf(slots)).containsExactly(12L);
        assertThat(slots.getFirst().segmentCount()).isEqualTo(1);
    }

    @Test
    @DisplayName("D = 41, N = 20: la ventana mide 1 minuto, K efectivo 1 y sortea con bound 1")
    void windowOfOneMinuteGivesOneSegment() {
        RecordingRandom random = new RecordingRandom(Pick.HIGH);

        List<PlannedSlot> slots = MeasurementScheduleCalculator.plan(START, 41, RULES, random);

        assertThat(minutesOf(slots)).containsExactly(20L);
        assertThat(slots.getFirst().segmentCount()).isEqualTo(1);
        assertThat(random.bounds).containsExactly(1);
    }

    @Test
    @DisplayName("D = 120, N = 20: dos tramos [20,60) y [60,100); extremos bajo y alto del sorteo")
    void twoSegmentsAtTheTwoSamplesCut() {
        RecordingRandom low = new RecordingRandom(Pick.LOW);
        RecordingRandom high = new RecordingRandom(Pick.HIGH);

        List<PlannedSlot> lowSlots = MeasurementScheduleCalculator.plan(START, 120, RULES, low);
        List<PlannedSlot> highSlots = MeasurementScheduleCalculator.plan(START, 120, RULES, high);

        assertThat(minutesOf(lowSlots)).containsExactly(20L, 60L);
        assertThat(minutesOf(highSlots)).containsExactly(59L, 99L);
        assertThat(low.bounds).containsExactly(40, 40);
        assertThat(lowSlots).extracting(PlannedSlot::segment).containsExactly(1, 2);
        assertThat(lowSlots).extracting(PlannedSlot::segmentCount).containsOnly(2);
        assertThat(lowSlots).extracting(PlannedSlot::windowStart).containsOnly(START.plus(20, ChronoUnit.MINUTES));
        assertThat(lowSlots).extracting(PlannedSlot::windowEnd).containsOnly(START.plus(100, ChronoUnit.MINUTES));
    }

    @Test
    @DisplayName("D = 121 pasa a 3 tramos de bound 27")
    void justOverTheTwoSamplesCutGivesThreeSegments() {
        RecordingRandom random = new RecordingRandom(Pick.LOW);

        List<PlannedSlot> slots = MeasurementScheduleCalculator.plan(START, 121, RULES, random);

        assertThat(slots).hasSize(3);
        assertThat(random.bounds).containsExactly(27, 27, 27);
        assertThat(minutesOf(slots)).containsExactly(20L, 47L, 74L);
    }

    @Test
    @DisplayName("D = 180 sigue en 3 tramos y D = 181 pasa a 4")
    void threeSamplesCutBoundary() {
        assertThat(MeasurementScheduleCalculator.plan(START, 180, RULES, new RecordingRandom(Pick.LOW))).hasSize(3);
        assertThat(MeasurementScheduleCalculator.plan(START, 181, RULES, new RecordingRandom(Pick.LOW))).hasSize(4);
    }

    @Test
    @DisplayName("N = 0, D = 90: la ventana es toda la clase")
    void zeroMarginUsesTheWholeClass() {
        List<PlannedSlot> slots = MeasurementScheduleCalculator.plan(START, 90, new MeasurementRules(0, 120, 180),
                new RecordingRandom(Pick.LOW));

        assertThat(slots).hasSize(2);
        assertThat(slots).extracting(PlannedSlot::windowStart).containsOnly(START);
        assertThat(slots).extracting(PlannedSlot::windowEnd).containsOnly(START.plus(90, ChronoUnit.MINUTES));
        assertThat(minutesOf(slots)).containsExactly(0L, 45L);
    }

    @Test
    @DisplayName("cortes invertidos (corte2 > corte3): el tramo de 3 nunca aplica")
    void invertedCutsSkipTheThreeSegmentTier() {
        MeasurementRules inverted = new MeasurementRules(20, 200, 150);

        assertThat(MeasurementScheduleCalculator.plan(START, 170, inverted, new RecordingRandom(Pick.LOW)))
                .hasSize(2);
        assertThat(MeasurementScheduleCalculator.plan(START, 210, inverted, new RecordingRandom(Pick.LOW)))
                .hasSize(4);
    }

    @Test
    @DisplayName("con 200 semillas y D de 40 a 345 cada minuto cae en su tramo, crece estrictamente y queda dentro de [N, D-N)")
    void randomizedMinutesStayInsideTheirSegments() {
        for (int seed = 0; seed < 200; seed++) {
            for (int duration = 40; duration <= 345; duration++) {
                List<PlannedSlot> slots = MeasurementScheduleCalculator.plan(START, duration, RULES,
                        new Random(seed));

                int usable = duration - 40;
                List<Long> minutes = minutesOf(slots);
                if (usable <= 0) {
                    assertThat(minutes).containsExactly(20L);
                    continue;
                }
                int k = slots.size();
                for (int i = 0; i < k; i++) {
                    long lo = 20 + (long) i * usable / k;
                    long hi = 20 + (long) (i + 1) * usable / k;
                    assertThat(minutes.get(i)).as("seed %d, D %d, tramo %d", seed, duration, i + 1)
                            .isGreaterThanOrEqualTo(lo).isLessThan(hi);
                }
                assertThat(minutes).isSorted();
                assertThat(minutes).doesNotHaveDuplicates();
                assertThat(minutes.getFirst()).isGreaterThanOrEqualTo(20L);
                assertThat(minutes.getLast()).isLessThan(duration - 20L);
            }
        }
    }

    @Test
    @DisplayName("D = 120, N = 20: el fin de cada tramo es inicio + 60 e inicio + 100")
    void segmentEndsFollowTheSegmentBoundaries() {
        List<PlannedSlot> slots = MeasurementScheduleCalculator.plan(START, 120, RULES, new RecordingRandom(Pick.LOW));

        assertThat(slots).extracting(PlannedSlot::segmentEnd)
                .containsExactly(START.plus(60, ChronoUnit.MINUTES), START.plus(100, ChronoUnit.MINUTES));
    }

    @Test
    @DisplayName("D = 40, N = 20 (ventana de un punto): el tramo termina con la clase")
    void singlePointWindowSegmentEndsWhenTheClassEnds() {
        List<PlannedSlot> slots = MeasurementScheduleCalculator.plan(START, 40, RULES, new RecordingRandom(Pick.LOW));

        assertThat(slots.getFirst().segmentEnd()).isEqualTo(START.plus(40, ChronoUnit.MINUTES));
    }

    @Test
    @DisplayName("con 200 semillas el sorteo cae antes del fin de su tramo, que empieza donde termina el anterior y el último cierra la ventana")
    void segmentEndsAreContiguousAndCloseTheWindow() {
        for (int seed = 0; seed < 200; seed++) {
            for (int duration = 42; duration <= 345; duration++) {
                List<PlannedSlot> slots = MeasurementScheduleCalculator.plan(START, duration, RULES,
                        new Random(seed));

                for (int i = 0; i < slots.size(); i++) {
                    PlannedSlot slot = slots.get(i);
                    assertThat(slot.scheduledAt()).as("seed %d, D %d, tramo %d", seed, duration, i + 1)
                            .isBefore(slot.segmentEnd());
                    if (i > 0) {
                        assertThat(slot.scheduledAt()).isAfterOrEqualTo(slots.get(i - 1).segmentEnd());
                        assertThat(slots.get(i - 1).segmentEnd()).isBefore(slot.segmentEnd());
                    }
                }
                assertThat(slots.getLast().segmentEnd()).isEqualTo(slots.getLast().windowEnd());
            }
        }
    }
}
