package ar.edu.utn.frc.siga.dashboard.service.impl;

import ar.edu.utn.frc.siga.common.util.RoomDate;
import ar.edu.utn.frc.siga.dashboard.model.AllocationCategory;
import ar.edu.utn.frc.siga.dashboard.model.AllocationUnitRow;
import ar.edu.utn.frc.siga.dashboard.model.ClassifiedAllocation;
import ar.edu.utn.frc.siga.dashboard.model.DashboardParameters;
import ar.edu.utn.frc.siga.dashboard.model.DashboardRules;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Occupied time, used seats and conflicts, per room and per building. Windows are added one at a time. */
final class RoomUsage {

    private record EventDate(Long eventId, LocalDate date) {
    }

    /** Seats of a class are its enrolled students, up to the seats of its rooms, split by capacity among them. */
    static final class Totals {
        private long occupiedMinutes;
        private double seatsUsed;
        private long seatsOffered;
        private final Set<EventDate> conflicts = new HashSet<>();

        long occupiedMinutes() {
            return occupiedMinutes;
        }

        int conflictClasses() {
            return conflicts.size();
        }

        Double seatUsagePercent() {
            return DashboardRules.percent(seatsUsed, seatsOffered);
        }
    }

    private final Map<Long, Totals> byClassroom = new HashMap<>();
    private final Map<Long, Totals> byBuilding = new HashMap<>();

    void add(List<AllocationUnitRow> units, DashboardParameters parameters) {
        Map<Long, ClassifiedAllocation> classified = DashboardCalculator.classify(units, parameters);
        Map<EventDate, List<AllocationUnitRow>> classes = new LinkedHashMap<>();
        Map<RoomDate, List<AllocationUnitRow>> rooms = new LinkedHashMap<>();
        for (AllocationUnitRow unit : units) {
            classes.computeIfAbsent(new EventDate(unit.eventId(), unit.date()), k -> new ArrayList<>()).add(unit);
            rooms.computeIfAbsent(new RoomDate(unit.classroomId(), unit.date()), k -> new ArrayList<>()).add(unit);
        }
        rooms.values().forEach(group -> {
            long minutes = DashboardCalculator.occupiedMinutes(group, parameters);
            classroom(group.getFirst()).occupiedMinutes += minutes;
            building(group.getFirst()).occupiedMinutes += minutes;
        });
        classes.forEach((key, group) -> {
            AllocationCategory category = classified.get(group.getFirst().allocationId()).category();
            boolean conflict = category == AllocationCategory.OVERLAP || category == AllocationCategory.OVERCROWDED;
            long capacity = group.stream().mapToLong(u -> u.capacity() == null ? 0 : u.capacity()).sum();
            for (AllocationUnitRow unit : group) {
                for (Totals totals : List.of(classroom(unit), building(unit))) {
                    if (conflict) {
                        totals.conflicts.add(key);
                    }
                    if (unit.capacity() != null && unit.capacity() > 0) {
                        totals.seatsOffered += unit.capacity();
                        totals.seatsUsed += Math.min(unit.enrolled(), capacity) * (double) unit.capacity() / capacity;
                    }
                }
            }
        });
    }

    Totals ofClassroom(Long id) {
        return byClassroom.getOrDefault(id, new Totals());
    }

    Totals ofBuilding(Long id) {
        return byBuilding.getOrDefault(id, new Totals());
    }

    private Totals classroom(AllocationUnitRow unit) {
        return byClassroom.computeIfAbsent(unit.classroomId(), k -> new Totals());
    }

    private Totals building(AllocationUnitRow unit) {
        return byBuilding.computeIfAbsent(unit.buildingId(), k -> new Totals());
    }
}
