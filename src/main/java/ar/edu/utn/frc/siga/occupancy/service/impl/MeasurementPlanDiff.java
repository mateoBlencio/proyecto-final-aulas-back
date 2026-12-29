package ar.edu.utn.frc.siga.occupancy.service.impl;

import ar.edu.utn.frc.siga.occupancy.model.CameraMeasurement;
import ar.edu.utn.frc.siga.occupancy.model.MeasurementStatus;
import ar.edu.utn.frc.siga.occupancy.service.impl.MeasurementScheduleCalculator.PlannedSlot;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

final class MeasurementPlanDiff {

    record PairKey(Long occurrenceId, Long classroomId) {}

    record DesiredMeasurement(Long occurrenceId, Long classOccurrenceId, Long classroomId, List<PlannedSlot> slots) {
        PairKey key() {
            return new PairKey(occurrenceId, classroomId);
        }
    }

    record Result(List<CameraMeasurement> toDiscard, List<CameraMeasurement> toCreate) {}

    private MeasurementPlanDiff() {}

    /**
     * Las filas con {@code scheduledAt <= now} no se descartan ni se recrean: las resuelve el worker.
     * Una fila que no está pendiente (en curso, medida, perdida) ocupa su tramo y nunca se descarta.
     * Todas ocupan su tramo, para no chocar con el índice único de tramos no descartados.
     */
    static Result diff(Collection<DesiredMeasurement> desired, Collection<CameraMeasurement> existing, Instant now) {
        Map<PairKey, DesiredMeasurement> desiredByKey = desired.stream()
                .collect(Collectors.toMap(DesiredMeasurement::key, Function.identity()));
        Map<PairKey, List<CameraMeasurement>> existingByKey = existing.stream()
                .filter(row -> row.getStatus() != MeasurementStatus.DISCARDED)
                .collect(Collectors.groupingBy(row -> new PairKey(row.getOccurrenceId(), row.getClassroomId())));

        List<CameraMeasurement> toDiscard = new ArrayList<>();
        List<CameraMeasurement> toCreate = new ArrayList<>();

        existingByKey.forEach((key, rows) -> {
            if (!desiredByKey.containsKey(key)) {
                rows.stream()
                        .filter(row -> row.getStatus() == MeasurementStatus.PENDING && row.getScheduledAt().isAfter(now))
                        .forEach(toDiscard::add);
            }
        });

        for (DesiredMeasurement pair : desiredByKey.values()) {
            List<CameraMeasurement> rows = existingByKey.getOrDefault(pair.key(), List.of());
            PlannedSlot first = pair.slots().get(0);
            Set<Integer> occupied = new HashSet<>();
            for (CameraMeasurement row : rows) {
                boolean taken = row.getStatus() != MeasurementStatus.PENDING;
                boolean past = !row.getScheduledAt().isAfter(now);
                boolean sameSignature = row.hasSignature(first.windowStart(), first.windowEnd(), first.segmentCount());
                if (taken || past || sameSignature) {
                    occupied.add(row.getSegment());
                } else {
                    toDiscard.add(row);
                }
            }
            for (PlannedSlot slot : pair.slots()) {
                if (!occupied.contains(slot.segment()) && slot.scheduledAt().isAfter(now)) {
                    toCreate.add(CameraMeasurement.builder()
                            .occurrenceId(pair.occurrenceId())
                            .classOccurrenceId(pair.classOccurrenceId())
                            .classroomId(pair.classroomId())
                            .segment(slot.segment())
                            .segmentCount(slot.segmentCount())
                            .windowStart(slot.windowStart())
                            .windowEnd(slot.windowEnd())
                            .scheduledAt(slot.scheduledAt())
                            .segmentEnd(slot.segmentEnd())
                            .status(MeasurementStatus.PENDING)
                            .build());
                }
            }
        }
        return new Result(toDiscard, toCreate);
    }
}
