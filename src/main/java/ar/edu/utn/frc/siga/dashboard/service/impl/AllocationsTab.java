package ar.edu.utn.frc.siga.dashboard.service.impl;

import ar.edu.utn.frc.siga.common.security.BuildingScope;
import ar.edu.utn.frc.siga.dashboard.dto.response.DashboardAllocationsResponseDto;
import ar.edu.utn.frc.siga.dashboard.dto.response.DashboardAllocationsResponseDto.AllocationStatusBucketDto;
import ar.edu.utn.frc.siga.dashboard.dto.response.DashboardAllocationsResponseDto.AllocationStatusSeriesDto;
import ar.edu.utn.frc.siga.dashboard.dto.response.DashboardAllocationsResponseDto.AllocationStatusTotalDto;
import ar.edu.utn.frc.siga.dashboard.dto.response.DashboardAllocationsResponseDto.NextDayDto;
import ar.edu.utn.frc.siga.dashboard.dto.response.DashboardAllocationsResponseDto.NextDaysDto;
import ar.edu.utn.frc.siga.dashboard.dto.response.DashboardAllocationsResponseDto.ReleasedHoursDto;
import ar.edu.utn.frc.siga.dashboard.dto.response.DashboardAllocationsResponseDto.ReleasedHoursReason;
import ar.edu.utn.frc.siga.dashboard.dto.response.DashboardAllocationsResponseDto.RoomChangeBucketDto;
import ar.edu.utn.frc.siga.dashboard.dto.response.DashboardAllocationsResponseDto.RoomChangeDistributionDto;
import ar.edu.utn.frc.siga.dashboard.dto.response.DashboardAllocationsResponseDto.RoomChangeTopDto;
import ar.edu.utn.frc.siga.dashboard.dto.response.DashboardAllocationsResponseDto.RoomChangesDto;
import ar.edu.utn.frc.siga.dashboard.dto.response.DashboardPeriodRangeDto;
import ar.edu.utn.frc.siga.dashboard.model.AllocationCategory;
import ar.edu.utn.frc.siga.dashboard.model.AllocationUnitRow;
import ar.edu.utn.frc.siga.dashboard.model.Availability;
import ar.edu.utn.frc.siga.dashboard.model.ClassifiedAllocation;
import ar.edu.utn.frc.siga.dashboard.model.DashboardRules;
import ar.edu.utn.frc.siga.dashboard.model.DateWindow;
import ar.edu.utn.frc.siga.dashboard.model.EventRow;
import ar.edu.utn.frc.siga.dashboard.model.PendingItemRow;
import ar.edu.utn.frc.siga.dashboard.model.ReleaseRow;
import ar.edu.utn.frc.siga.dashboard.model.ResolvedPeriod;
import ar.edu.utn.frc.siga.dashboard.model.RoomChangeRow;
import ar.edu.utn.frc.siga.dashboard.repository.DashboardReadRepository;
import ar.edu.utn.frc.siga.dashboard.repository.DashboardTabRepository;
import java.time.Clock;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** Tab "Asignaciones": what needs attention this week, how classes are placed and how much rooms change. */
@Component
@RequiredArgsConstructor
class AllocationsTab {

    private static final int NEXT_DAYS = 7;
    private static final int TOP_LIMIT = 5;
    private static final int MANY_CHANGES = 4;
    private static final Set<String> TO_DO = Set.of("NEW", "DERIVED_TO_BUILDING", "IN_EVALUATION");

    private final DashboardReadRepository readRepository;
    private final DashboardTabRepository repository;
    private final AvailabilityCalendar availabilityCalendar;
    private final DashboardParametersProvider parametersProvider;
    private final Clock clock;

    /** Classes per category, counting a class once even if it has several rooms. {@code unallocated} null: unknown. */
    private record DayStatus(Map<AllocationCategory, Integer> categories, Long unallocated) {

        static DayStatus empty(BuildingScope scope) {
            return new DayStatus(Map.of(), scope.isUnrestricted() ? 0L : null);
        }

        int count(AllocationCategory category) {
            return categories.getOrDefault(category, 0);
        }

        int allocated() {
            return categories.values().stream().mapToInt(Integer::intValue).sum();
        }

        DayStatus plus(DayStatus other) {
            Map<AllocationCategory, Integer> sum = new EnumMap<>(AllocationCategory.class);
            sum.putAll(categories);
            other.categories.forEach((category, count) -> sum.merge(category, count, Integer::sum));
            return new DayStatus(sum, unallocated == null ? null : unallocated + other.unallocated);
        }
    }

    DashboardAllocationsResponseDto build(TabContext context) {
        LocalDate today = LocalDate.now(clock);
        BuildingScope scope = context.scope();
        ResolvedPeriod period = context.period();
        List<BucketRange> buckets = BucketRange.of(period);
        return new DashboardAllocationsResponseDto(DashboardPeriodRangeDto.of(period), context.buildingId(),
                nextDays(today, scope), status(period, buckets, scope),
                roomChanges(period, buckets, today, scope), releases(period, scope));
    }

    private NextDaysDto nextDays(LocalDate today, BuildingScope scope) {
        LocalDate last = today.plusDays(NEXT_DAYS - 1L);
        Availability availability = availabilityCalendar.resolve(today, last);
        Map<LocalDate, DayStatus> byDay = statusByDay(new DateWindow(today, last), availability, scope);
        Map<LocalDate, Long> requests = readRepository.findOpenItems().stream()
                .filter(item -> item.date() != null && TO_DO.contains(item.status()) && inScope(item, scope))
                .collect(Collectors.groupingBy(PendingItemRow::date, Collectors.counting()));
        List<NextDayDto> days = today.datesUntil(last.plusDays(1)).map(day -> {
            DayStatus status = byDay.getOrDefault(day, DayStatus.empty(scope));
            return new NextDayDto(day, !availability.availableDays().contains(day), status.unallocated(),
                    status.count(AllocationCategory.OVERCROWDED), status.count(AllocationCategory.OVERLAP),
                    requests.getOrDefault(day, 0L).intValue());
        }).toList();
        return new NextDaysDto(today, last, availability.availableDays().size(), days);
    }

    private static boolean inScope(PendingItemRow item, BuildingScope scope) {
        return scope.isUnrestricted() || (item.derivedBuildingId() != null && scope.allows(item.derivedBuildingId()));
    }

    private Map<LocalDate, DayStatus> statusByDay(DateWindow window, Availability availability, BuildingScope scope) {
        List<AllocationUnitRow> units = readRepository.findUnits(window.from(), window.to(), scope).stream()
                .filter(unit -> availability.availableDays().contains(unit.date()))
                .toList();
        Map<Long, ClassifiedAllocation> classified = DashboardCalculator.classify(units, parametersProvider.current());
        Map<LocalDate, Set<Long>> countedByDay = new HashMap<>();
        Map<LocalDate, Map<AllocationCategory, Integer>> categories = new HashMap<>();
        for (AllocationUnitRow unit : units) {
            if (scope.allows(unit.buildingId())
                    && countedByDay.computeIfAbsent(unit.date(), k -> new HashSet<>()).add(unit.eventId())) {
                categories.computeIfAbsent(unit.date(), k -> new EnumMap<>(AllocationCategory.class))
                        .merge(classified.get(unit.allocationId()).category(), 1, Integer::sum);
            }
        }
        Map<LocalDate, Long> unallocated = scope.isUnrestricted()
                ? readRepository.countUnallocatedByDate(window.from(), window.to()) : null;
        Map<LocalDate, DayStatus> result = new HashMap<>();
        for (LocalDate day : availability.availableDays()) {
            result.put(day, new DayStatus(categories.getOrDefault(day, Map.of()),
                    unallocated == null ? null : unallocated.getOrDefault(day, 0L)));
        }
        return result;
    }

    private AllocationStatusSeriesDto status(ResolvedPeriod period, List<BucketRange> buckets, BuildingScope scope) {
        Map<String, DayStatus> byBucket = new HashMap<>();
        for (DateWindow window : period.windows()) {
            Availability availability = availabilityCalendar.resolve(window.from(), window.to());
            statusByDay(window, availability, scope).forEach((day, status) ->
                    byBucket.merge(BucketRange.containing(buckets, day).key(), status, DayStatus::plus));
        }
        DayStatus total = byBucket.values().stream().reduce(DayStatus.empty(scope), DayStatus::plus);
        List<AllocationStatusBucketDto> rows = buckets.stream()
                .map(bucket -> bucket(bucket, byBucket.getOrDefault(bucket.key(), DayStatus.empty(scope)), period))
                .toList();
        return new AllocationStatusSeriesDto(BucketRange.granularity(period.type()), rows, total(total));
    }

    private static AllocationStatusBucketDto bucket(BucketRange b, DayStatus status, ResolvedPeriod period) {
        if (b.from().isAfter(period.to())) {
            return new AllocationStatusBucketDto(b.key(), b.from(), b.to(), true, false, null, null, null, null, null,
                    null, null, null, null, null, null);
        }
        AllocationStatusTotalDto t = total(status);
        return new AllocationStatusBucketDto(b.key(), b.from(), b.to(), false, period.partial() && period.to().isBefore(b.to()),
                t.allocated(), t.adequate(), t.underused(), t.overcrowded(), t.overlapping(), t.unallocated(),
                t.adequatePercent(), t.underusedPercent(), t.overcrowdedPercent(), t.overlappingPercent(),
                t.unallocatedPercent());
    }

    private static AllocationStatusTotalDto total(DayStatus s) {
        int allocated = s.allocated();
        int adequate = s.count(AllocationCategory.ADEQUATE);
        int underused = s.count(AllocationCategory.UNDERUSED);
        int overcrowded = s.count(AllocationCategory.OVERCROWDED);
        int overlapping = s.count(AllocationCategory.OVERLAP);
        return new AllocationStatusTotalDto(allocated, adequate, underused, overcrowded, overlapping, s.unallocated(),
                percent(adequate, allocated), percent(underused, allocated), percent(overcrowded, allocated),
                percent(overlapping, allocated),
                s.unallocated() == null ? null
                        : DashboardRules.percent(s.unallocated().longValue(), allocated + s.unallocated()));
    }

    private static Double percent(long part, long total) {
        return DashboardRules.percent(part, total);
    }

    private RoomChangesDto roomChanges(ResolvedPeriod period, List<BucketRange> buckets, LocalDate today,
                                       BuildingScope scope) {
        List<RoomChangeRow> changes = repository.findRoomChanges(period.from(), period.to(), scope);
        Map<Long, Integer> changesByEvent = countByEvent(changes);
        Map<Long, Integer> requestsByEvent = repository.countRequestsByEvent(period.from(), period.to(), scope);
        LocalDate since = repository.roomChangesCompleteSince()
                .filter(date -> date.isAfter(period.from())).orElse(null);

        Map<String, List<RoomChangeRow>> byBucket = changes.stream()
                .collect(Collectors.groupingBy(change -> BucketRange.containing(buckets, change.date()).key()));
        List<RoomChangeBucketDto> rows = buckets.stream()
                .map(bucket -> changeBucket(bucket, byBucket.getOrDefault(bucket.key(), List.of()), since, today))
                .toList();
        List<RoomChangeDistributionDto> distribution = IntStream.rangeClosed(1, MANY_CHANGES)
                .mapToObj(times -> new RoomChangeDistributionDto(times, withTimes(changesByEvent.values(), times),
                        withTimes(requestsByEvent.values(), times)))
                .toList();
        return new RoomChangesDto(changes.size(), changesByEvent.size(), since, rows, distribution,
                top(changesByEvent, requestsByEvent));
    }

    private static Map<Long, Integer> countByEvent(List<RoomChangeRow> changes) {
        Map<Long, Integer> counts = new HashMap<>();
        changes.forEach(change -> counts.merge(change.eventId(), 1, Integer::sum));
        return counts;
    }

    private static RoomChangeBucketDto changeBucket(BucketRange bucket, List<RoomChangeRow> changes, LocalDate since,
                                                    LocalDate today) {
        if (bucket.from().isAfter(today) || (since != null && bucket.to().isBefore(since))) {
            return new RoomChangeBucketDto(bucket.key(), null, null, null);
        }
        int administrator = (int) changes.stream().filter(RoomChangeRow::byAdministrator).count();
        return new RoomChangeBucketDto(bucket.key(), changes.size(), administrator, changes.size() - administrator);
    }

    private static int withTimes(Collection<Integer> counts, int times) {
        return (int) counts.stream()
                .filter(count -> times == MANY_CHANGES ? count >= MANY_CHANGES : count == times)
                .count();
    }

    private List<RoomChangeTopDto> top(Map<Long, Integer> changesByEvent, Map<Long, Integer> requestsByEvent) {
        List<Long> candidates = changesByEvent.entrySet().stream()
                .filter(entry -> entry.getValue() >= 2)
                .sorted(Map.Entry.<Long, Integer>comparingByValue(Comparator.reverseOrder())
                        .thenComparing(Map.Entry.comparingByKey()))
                .limit(TOP_LIMIT)
                .map(Map.Entry::getKey)
                .toList();
        Map<Long, EventRow> events = repository.findEvents(candidates).stream()
                .collect(Collectors.toMap(EventRow::id, event -> event));
        return candidates.stream()
                .map(events::get)
                .map(event -> new RoomChangeTopDto(event.id(), event.subject(), event.course(),
                        changesByEvent.get(event.id()), requestsByEvent.getOrDefault(event.id(), 0)))
                .toList();
    }

    private List<ReleasedHoursDto> releases(ResolvedPeriod period, BuildingScope scope) {
        Map<String, long[]> minutes = new TreeMap<>();
        for (DateWindow window : period.windows()) {
            Set<LocalDate> availableDays = availabilityCalendar.resolve(window.from(), window.to()).availableDays();
            for (ReleaseRow row : repository.findReleases(window.from(), window.to(), scope)) {
                if (availableDays.contains(row.date())) {
                    long[] sum = minutes.computeIfAbsent(row.reason(), k -> new long[2]);
                    sum[0] += row.minutes();
                    sum[1] += row.reusedMinutes();
                }
            }
        }
        return Arrays.stream(ReleasedHoursReason.values()).map(reason -> {
            long[] sum = minutes.getOrDefault(reason.name(), new long[2]);
            return new ReleasedHoursDto(reason, DashboardRules.hours(sum[0]), DashboardRules.hours(sum[1]));
        }).toList();
    }
}
