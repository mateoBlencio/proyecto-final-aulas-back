package ar.edu.utn.frc.siga.occupancy.service.impl;

import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

final class AttendanceCalculator {

    record RoomCounts(int planned, List<Integer> counts) {}

    record ClassValue(Integer value, int valid, int planned, boolean partial) {}

    private AttendanceCalculator() {
    }

    // El máximo: un recreo solo puede bajar el conteo.
    static Integer roomValue(List<Integer> counts) {
        return counts.isEmpty() ? null : Collections.max(counts);
    }

    static ClassValue classValue(Collection<RoomCounts> rooms) {
        List<Integer> roomValues = rooms.stream().map(room -> roomValue(room.counts())).toList();
        List<Integer> measured = roomValues.stream().filter(Objects::nonNull).toList();
        Integer value = measured.isEmpty() ? null : measured.stream().mapToInt(Integer::intValue).sum();
        return new ClassValue(value,
                rooms.stream().mapToInt(room -> room.counts().size()).sum(),
                rooms.stream().mapToInt(RoomCounts::planned).sum(),
                value != null && measured.size() < roomValues.size());
    }
}
