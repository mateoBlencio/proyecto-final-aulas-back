package ar.edu.utn.frc.siga.dashboard.service.impl;

import ar.edu.utn.frc.siga.common.security.BuildingScope;
import ar.edu.utn.frc.siga.dashboard.model.AllocationUnitRow;
import ar.edu.utn.frc.siga.dashboard.model.Availability;
import ar.edu.utn.frc.siga.dashboard.model.BuildingRoomsRow;
import ar.edu.utn.frc.siga.dashboard.model.CalculationInput;
import ar.edu.utn.frc.siga.dashboard.model.DashboardParameters;
import ar.edu.utn.frc.siga.dashboard.model.PeriodMetrics;
import ar.edu.utn.frc.siga.dashboard.model.ScopeMetrics;
import ar.edu.utn.frc.siga.dashboard.repository.DashboardReadRepository;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** Computes the allocation metrics of a date range for a building scope. Shared by week, month and snapshots. */
@Component
@RequiredArgsConstructor
public class DashboardMetricsService {

    private final DashboardReadRepository repository;
    private final AvailabilityCalendar availabilityCalendar;
    private final DashboardParametersProvider parametersProvider;

    @Transactional(readOnly = true)
    public PeriodMetrics compute(LocalDate from, LocalDate to, BuildingScope scope) {
        DashboardParameters parameters = parametersProvider.current();
        Availability availability = availabilityCalendar.resolve(from, to);
        List<BuildingRoomsRow> buildings = repository.findBuildings(scope);
        List<AllocationUnitRow> units = repository.findUnits(from, to, scope).stream()
                .filter(unit -> availability.availableDays().contains(unit.date()))
                .toList();

        Map<Long, ScopeMetrics> byBuilding = DashboardCalculator.calculate(
                new CalculationInput(availability.availableDays(), buildings, units, parameters));
        ScopeMetrics campus = DashboardCalculator.sum(byBuilding.values(), parameters);

        Long unallocated = scope.isUnrestricted() ? countUnallocated(from, to, availability) : null;
        return new PeriodMetrics(byBuilding, campus, buildings, units, unallocated, availability, parameters);
    }

    /**
     * Adds up the metrics of two non-contiguous periods ({@code b} the later one): absolutes and available days are
     * summed, room count is the one of {@code b}, excluded days concatenated. Units are dropped; the response does not use them.
     */
    static PeriodMetrics add(PeriodMetrics a, PeriodMetrics b) {
        Map<Long, ScopeMetrics> byBuilding = new LinkedHashMap<>(a.byBuilding());
        b.byBuilding().forEach((id, metrics) -> byBuilding.merge(id, metrics, DashboardMetricsService::addScopes));
        Map<Long, BuildingRoomsRow> buildings = new LinkedHashMap<>();
        Stream.concat(a.buildings().stream(), b.buildings().stream()).forEach(row -> buildings.putIfAbsent(row.buildingId(), row));
        Long unallocated = a.unallocated() == null || b.unallocated() == null ? null
                : a.unallocated() + b.unallocated();
        Availability availability = new Availability(
                Stream.concat(a.availability().availableDays().stream(), b.availability().availableDays().stream())
                        .collect(Collectors.toSet()),
                Stream.concat(a.availability().excludedDays().stream(), b.availability().excludedDays().stream())
                        .toList());
        return new PeriodMetrics(byBuilding, addScopes(a.campus(), b.campus()), buildings.values().stream()
                        .sorted(Comparator.comparing(BuildingRoomsRow::code, Comparator.nullsLast(Comparator.<Integer>naturalOrder()))
                                .thenComparing(BuildingRoomsRow::buildingId))
                        .toList(),
                List.of(), unallocated, availability, a.parameters());
    }

    private static ScopeMetrics addScopes(ScopeMetrics a, ScopeMetrics b) {
        ScopeMetrics sum = a.plus(b);
        return new ScopeMetrics(b.roomCount(), a.availableDays() + b.availableDays(), sum.categories(),
                sum.occupiedRoomMinutes(), sum.availableRoomMinutes(), sum.occupiedBySlot(), sum.availableBySlot(),
                sum.bySource());
    }

    private long countUnallocated(LocalDate from, LocalDate to, Availability availability) {
        return repository.countUnallocatedByDate(from, to).entrySet().stream()
                .filter(entry -> availability.availableDays().contains(entry.getKey()))
                .mapToLong(Map.Entry::getValue)
                .sum();
    }
}
