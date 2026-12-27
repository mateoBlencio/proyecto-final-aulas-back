package ar.edu.utn.frc.siga.occupancy.service.impl;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.random.RandomGenerator;

final class MeasurementScheduleCalculator {

    record MeasurementRules(int marginMinutes, int twoSamplesMaxMinutes, int threeSamplesMaxMinutes) {}

    record PlannedSlot(int segment, int segmentCount, Instant windowStart, Instant windowEnd, Instant scheduledAt) {}

    private MeasurementScheduleCalculator() {}

    static List<PlannedSlot> plan(Instant classStart, int durationMinutes, MeasurementRules rules,
                                  RandomGenerator random) {
        int margin = rules.marginMinutes();
        int usable = durationMinutes - 2 * margin;
        if (usable <= 0) {
            Instant middle = classStart.plus(durationMinutes / 2, ChronoUnit.MINUTES);
            return List.of(new PlannedSlot(1, 1, middle, middle, middle));
        }
        int segments = Math.min(segmentsFor(durationMinutes, rules), usable);
        Instant windowStart = classStart.plus(margin, ChronoUnit.MINUTES);
        Instant windowEnd = classStart.plus(durationMinutes - margin, ChronoUnit.MINUTES);
        List<PlannedSlot> slots = new ArrayList<>(segments);
        for (int i = 0; i < segments; i++) {
            int low = margin + i * usable / segments;
            int high = margin + (i + 1) * usable / segments;
            int minute = low + random.nextInt(high - low);
            slots.add(new PlannedSlot(i + 1, segments, windowStart, windowEnd,
                    classStart.plus(minute, ChronoUnit.MINUTES)));
        }
        return slots;
    }

    private static int segmentsFor(int durationMinutes, MeasurementRules rules) {
        if (durationMinutes <= rules.twoSamplesMaxMinutes()) {
            return 2;
        }
        return durationMinutes <= rules.threeSamplesMaxMinutes() ? 3 : 4;
    }
}
