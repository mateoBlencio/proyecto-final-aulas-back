package ar.edu.utn.frc.siga.allocation.service.impl;

import java.util.Locale;
import java.util.HashMap;
import java.text.Collator;
import ar.edu.utn.frc.siga.space.service.BuildingService;
import ar.edu.utn.frc.siga.allocation.dto.response.SpecialtyEventCountDto;
import ar.edu.utn.frc.siga.allocation.dto.OccurrenceBoardFilter;
import ar.edu.utn.frc.siga.allocation.dto.response.NotPermittedIssueDto;
import ar.edu.utn.frc.siga.allocation.dto.response.OccurrenceBoardAllocationDto;
import ar.edu.utn.frc.siga.allocation.dto.response.OccurrenceBoardClassroomDto;
import ar.edu.utn.frc.siga.allocation.dto.response.OccurrenceBoardDateDto;
import ar.edu.utn.frc.siga.allocation.dto.response.OccurrenceBoardEventDto;
import ar.edu.utn.frc.siga.allocation.dto.response.OccurrenceBoardGroupsDto;
import ar.edu.utn.frc.siga.allocation.dto.response.OccurrenceBoardGroupsDto.Group;
import ar.edu.utn.frc.siga.allocation.dto.response.OccurrenceBoardGroupsDto.Key;
import ar.edu.utn.frc.siga.allocation.dto.response.OccurrenceBoardFutureDateDto;
import ar.edu.utn.frc.siga.allocation.dto.response.OccurrenceBoardSlotDto;
import ar.edu.utn.frc.siga.allocation.dto.response.OccurrenceBoardSummaryDto;
import ar.edu.utn.frc.siga.allocation.dto.response.OccurrenceIssueDto;
import ar.edu.utn.frc.siga.allocation.dto.response.OvercrowdedIssueDto;
import ar.edu.utn.frc.siga.allocation.dto.response.OverlapIssueDto;
import ar.edu.utn.frc.siga.allocation.dto.response.UnallocatedIssueDto;
import ar.edu.utn.frc.siga.allocation.model.Allocation;
import ar.edu.utn.frc.siga.allocation.model.FutureDateRoom;
import ar.edu.utn.frc.siga.allocation.model.OccurrenceIssueType;
import ar.edu.utn.frc.siga.allocation.repository.AllocationRepository;
import ar.edu.utn.frc.siga.allocation.repository.RoomChangeRepository;
import ar.edu.utn.frc.siga.allocation.repository.UnallocatedBySpecialtyRepository;
import ar.edu.utn.frc.siga.allocation.service.OccurrenceBoardService;
import ar.edu.utn.frc.siga.allocation.validator.OccupiedSlot;
import ar.edu.utn.frc.siga.common.security.BuildingScope;
import ar.edu.utn.frc.siga.common.security.BuildingScopeResolver;
import ar.edu.utn.frc.siga.common.security.Permission;
import ar.edu.utn.frc.siga.common.util.Clashes;
import ar.edu.utn.frc.siga.common.util.Maps;
import ar.edu.utn.frc.siga.common.util.Overcrowding;
import ar.edu.utn.frc.siga.common.util.Paging;
import ar.edu.utn.frc.siga.common.util.RoomDate;
import ar.edu.utn.frc.siga.events.dto.response.AcademicEventResponseDto;
import ar.edu.utn.frc.siga.events.dto.response.OccurrenceSlotDto;
import ar.edu.utn.frc.siga.events.model.OccurrenceStatus;
import ar.edu.utn.frc.siga.events.model.ReleaseReason;
import ar.edu.utn.frc.siga.events.service.AcademicEventService;
import ar.edu.utn.frc.siga.events.service.OccurrenceService;
import ar.edu.utn.frc.siga.space.dto.response.ClassroomResponseDto;
import ar.edu.utn.frc.siga.space.dto.response.ClassroomSubjectPermissionDto;
import ar.edu.utn.frc.siga.space.service.ClassroomService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class OccurrenceBoardServiceImpl implements OccurrenceBoardService {

    private static final String NEXT_UNALLOCATED_DATE = "nextUnallocatedDate";
    private static final String NEXT_DATE = "nextDate";
    private static final String ROOM_CHANGE_COUNT = "roomChangeCount";
    private static final Set<String> SORTABLE = Stream.concat(UnallocatedConflictComparator.SORTABLE.stream(),
            Stream.of(NEXT_UNALLOCATED_DATE, NEXT_DATE, ROOM_CHANGE_COUNT)).collect(Collectors.toUnmodifiableSet());

    private final OccurrenceService occurrenceService;
    private final AllocationRepository allocationRepository;
    private final AcademicEventService academicEventService;
    private final ClassroomService classroomService;
    private final BuildingScopeResolver buildingScopeResolver;
    private final ConflictDateRange dateRange;
    private final OccurrenceBoardCache cache;
    private final UnallocatedBySpecialtyRepository unallocatedBySpecialtyRepository;
    private final RoomChangeRepository roomChangeRepository;
    private final BuildingService buildingService;

    @Override
    public Page<OccurrenceBoardEventDto> findBoard(OccurrenceBoardFilter filter, Pageable pageable) {
        Paging.requireSortable(pageable.getSort(), SORTABLE);
        List<OccurrenceBoardEventDto> items = matchingBoard(filter);
        items.sort(UnallocatedConflictComparator.of(pageable.getSort(), OccurrenceBoardEventDto::event,
                Map.of(NEXT_UNALLOCATED_DATE, order -> byDate(order, OccurrenceBoardEventDto::nextUnallocatedDate),
                        NEXT_DATE, order -> byDate(order, OccurrenceBoardEventDto::nextDate),
                        ROOM_CHANGE_COUNT, OccurrenceBoardServiceImpl::byRoomChangeCount)));

        log.info("Tablero de ocurrencias listado: onlyFuture={}, issues={}, eventos={}",
                filter.onlyFuture(), filter.issues(), items.size());
        return Paging.of(items, PageRequest.of(pageable.getPageNumber(), pageable.getPageSize()));
    }

    private List<OccurrenceBoardEventDto> matchingBoard(OccurrenceBoardFilter filter) {
        ConflictDateRange.Range range = resolveRange(filter);
        OccurrenceBoardCache.Key key = new OccurrenceBoardCache.Key(scopeOf(filter), range.from(), range.to(),
                filter.onlyFuture(), filter.issues(), filter.q(), filter.dayOfWeek(), filter.specialties(),
                filter.buildingId(), filter.roomChangesFrom(), filter.roomChangesTo());
        List<OccurrenceBoardEventDto> items = new ArrayList<>(cache.get(key, () -> computeBoard(key)));
        Integer minRoomChanges = filter.minRoomChanges();
        items.removeIf(minRoomChanges == null
                ? item -> item.occurrences().isEmpty()
                : item -> item.roomChangeCount() < minRoomChanges);
        return items;
    }

    private BuildingScope scopeOf(OccurrenceBoardFilter filter) {
        Long buildingId = filter.buildingId();
        if (buildingId == null) {
            return buildingScopeResolver.scopeFor(Permission.CONFLICT_READ);
        }
        buildingService.findById(buildingId);
        buildingScopeResolver.requireAccess(Permission.CONFLICT_READ, buildingId);
        return BuildingScope.of(Set.of(buildingId));
    }

    @Override
    public OccurrenceBoardGroupsDto countByDateGroup(OccurrenceBoardFilter filter) {
        List<OccurrenceBoardEventDto> items = matchingBoard(filter);
        LocalDate today = LocalDate.now();
        LocalDate sunday = today.with(TemporalAdjusters.nextOrSame(DayOfWeek.SUNDAY));
        Map<Key, Integer> counts = new EnumMap<>(Key.class);
        items.stream()
                .map(filter.onlyUnallocated() ? OccurrenceBoardEventDto::nextUnallocatedDate : OccurrenceBoardEventDto::nextDate)
                .forEach(date -> counts.merge(groupOf(date, sunday), 1, Integer::sum));
        return new OccurrenceBoardGroupsDto(items.size(), List.of(
                new Group(Key.THIS_WEEK, today, sunday, counts.getOrDefault(Key.THIS_WEEK, 0)),
                new Group(Key.NEXT_WEEK, sunday.plusDays(1), sunday.plusWeeks(1), counts.getOrDefault(Key.NEXT_WEEK, 0)),
                new Group(Key.LATER, sunday.plusWeeks(1).plusDays(1), null, counts.getOrDefault(Key.LATER, 0)),
                new Group(Key.NO_UPCOMING, null, null, counts.getOrDefault(Key.NO_UPCOMING, 0))));
    }

    private static Key groupOf(LocalDate date, LocalDate sunday) {
        if (date == null) {
            return Key.NO_UPCOMING;
        }
        if (!date.isAfter(sunday)) {
            return Key.THIS_WEEK;
        }
        return date.isAfter(sunday.plusWeeks(1)) ? Key.LATER : Key.NEXT_WEEK;
    }

    @Override
    public List<SpecialtyEventCountDto> countBySpecialty(OccurrenceBoardFilter filter) {
        List<SpecialtyEventCountDto> counts =
                filter.onlyUnallocated() && filter.minRoomChanges() == null && filter.buildingId() == null
                        ? countUnallocatedBySpecialty(filter) : countBoardBySpecialty(filter);
        log.info("Eventos contados por especialidad: onlyFuture={}, issues={}, especialidades={}",
                filter.onlyFuture(), filter.issues(), counts.size());
        return counts;
    }

    /** Same count as the board, in a single query: the most frequent case does not need the whole board. */
    private List<SpecialtyEventCountDto> countUnallocatedBySpecialty(OccurrenceBoardFilter filter) {
        ConflictDateRange.Range range = resolveRange(filter);
        return unallocatedBySpecialtyRepository.count(range.from(), range.to(),
                filter.onlyFuture() ? LocalDateTime.now() : null, filter.q(), filter.dayOfWeek(), scopeOf(filter));
    }

    private List<SpecialtyEventCountDto> countBoardBySpecialty(OccurrenceBoardFilter filter) {
        Map<String, Long> counts = new HashMap<>();
        matchingBoard(filter).forEach(item ->
                counts.merge(AcademicEventMatcher.specialtyOf(item.event()), 1L, Long::sum));
        return counts.entrySet().stream()
                .map(entry -> new SpecialtyEventCountDto(entry.getKey(), entry.getValue()))
                .sorted(Comparator.comparing(SpecialtyEventCountDto::specialty,
                        Comparator.nullsLast(Collator.getInstance(Locale.of("es")))))
                .toList();
    }

    private ConflictDateRange.Range resolveRange(OccurrenceBoardFilter filter) {
        return filter.onlyFuture() ? dateRange.resolve(filter.from(), filter.to())
                : dateRange.resolveFromPeriodStart(filter.from(), filter.to());
    }

    private static Comparator<OccurrenceBoardEventDto> byRoomChangeCount(Sort.Order order) {
        Comparator<OccurrenceBoardEventDto> ascending = Comparator.comparingInt(OccurrenceBoardEventDto::roomChangeCount);
        return order.isAscending() ? ascending : ascending.reversed();
    }

    private static Comparator<OccurrenceBoardEventDto> byDate(Sort.Order order,
                                                              Function<OccurrenceBoardEventDto, LocalDate> date) {
        Comparator<LocalDate> direction = order.isAscending()
                ? Comparator.naturalOrder() : Comparator.reverseOrder();
        return Comparator.comparing(date, Comparator.nullsLast(direction));
    }

    @Override
    public void invalidateCache() {
        cache.invalidate();
    }

    private List<OccurrenceBoardEventDto> computeBoard(OccurrenceBoardCache.Key key) {
        BoardInput input = key.issues().equals(Set.of(OccurrenceIssueType.UNALLOCATED))
                ? loadUnallocatedCandidates(key) : loadWholeRange(key);

        Map<Long, Map<LocalDate, List<OccurrenceSlotDto>>> slotsByEventDate = input.slots().stream()
                .filter(o -> input.matchingEventIds().contains(o.eventId()))
                .filter(o -> !(key.onlyFuture() && o.isPast()))
                .collect(Collectors.groupingBy(OccurrenceSlotDto::eventId, LinkedHashMap::new,
                        Collectors.groupingBy(OccurrenceSlotDto::date, TreeMap::new, Collectors.toList())));

        Map<Long, Integer> roomChanges = roomChangeRepository.countByEvent(slotsByEventDate.keySet(), key.scope(),
                key.roomChangesFrom(), key.roomChangesTo());
        List<OccurrenceBoardEventDto> items = new ArrayList<>();
        slotsByEventDate.forEach((eventId, slotsByDate) -> {
            AcademicEventResponseDto event = input.eventById().get(eventId);
            List<OccurrenceBoardDateDto> dates = slotsByDate.values().stream()
                    .flatMap(group -> buildDate(group, event, input.board()).stream())
                    .toList();
            List<OccurrenceBoardDateDto> shown = dates.stream()
                    .filter(d -> matchesIssues(d, key.issues()))
                    .toList();
            int changes = roomChanges.getOrDefault(eventId, 0);
            if (dates.isEmpty() && changes > 0 && key.issues().isEmpty()) {
                items.add(new OccurrenceBoardEventDto(event, summarize(dates), dates, null, List.of(),
                        nextDateOf(slotsByDate), changes));
            } else if (!shown.isEmpty()) {
                List<OccurrenceBoardFutureDateDto> futureDates = futureDatesOf(dates);
                items.add(new OccurrenceBoardEventDto(event, summarize(dates), shown,
                        nextUnallocated(futureDates), futureDates,
                        futureDates.isEmpty() ? null : futureDates.getFirst().date(),
                        changes));
            }
        });
        return items;
    }

    /** Of a class with no date to show: it had room changes in the building but is no longer there. */
    private static LocalDate nextDateOf(Map<LocalDate, List<OccurrenceSlotDto>> slotsByDate) {
        return slotsByDate.values().stream()
                .flatMap(List::stream)
                .filter(slot -> !slot.isPast())
                .map(OccurrenceSlotDto::date)
                .min(Comparator.naturalOrder())
                .orElse(null);
    }

    private static List<OccurrenceBoardFutureDateDto> futureDatesOf(List<OccurrenceBoardDateDto> dates) {
        return dates.stream()
                .filter(d -> !d.past())
                .map(d -> new OccurrenceBoardFutureDateDto(d.date(), roomOf(d)))
                .toList();
    }

    private static FutureDateRoom roomOf(OccurrenceBoardDateDto date) {
        if (typesOf(date).contains(OccurrenceIssueType.UNALLOCATED)) {
            return FutureDateRoom.UNALLOCATED;
        }
        return date.requiredRooms() == 0 ? FutureDateRoom.RELEASED : FutureDateRoom.ALLOCATED;
    }

    private static LocalDate nextUnallocated(List<OccurrenceBoardFutureDateDto> futureDates) {
        return futureDates.stream()
                .filter(d -> d.room() == FutureDateRoom.UNALLOCATED)
                .map(OccurrenceBoardFutureDateDto::date)
                .findFirst()
                .orElse(null);
    }

    private BoardInput loadWholeRange(OccurrenceBoardCache.Key key) {
        List<OccurrenceSlotDto> slots = shownOnBoard(occurrenceService.findSlotsBetween(key.from(), key.to()));
        Map<Long, AcademicEventResponseDto> eventById = Maps.byId(
                academicEventService.findByIds(ids(slots, OccurrenceSlotDto::eventId)),
                AcademicEventResponseDto::id);
        Map<Long, Allocation> allocationByOccurrence = allocationsOf(slots);
        Map<Long, List<OverlapIssueDto>> overlaps = overlapsByOccurrence(
                occupancy(slots, allocationByOccurrence), slot -> true, ids -> eventById);
        return new BoardInput(slots, eventById, matching(eventById, key),
                loadBoard(slots, allocationByOccurrence, overlaps, key));
    }

    private BoardInput loadUnallocatedCandidates(OccurrenceBoardCache.Key key) {
        Map<Long, AcademicEventResponseDto> eventById = Maps.byId(
                academicEventService.findByIds(allocationRepository
                        .findEventIdsWithUnallocatedOccurrencesBetween(key.from(), key.to())),
                AcademicEventResponseDto::id);
        Set<Long> matchingEventIds = matching(eventById, key);
        List<OccurrenceSlotDto> slots = shownOnBoard(occurrenceService.findVisibleSlotsByEvents(matchingEventIds, key.from()))
                .stream()
                .filter(o -> !o.date().isAfter(key.to()))
                .toList();
        Map<Long, Allocation> allocationByOccurrence = allocationsOf(slots);
        List<OccupiedSlot> own = occupancy(slots, allocationByOccurrence);
        Set<Long> ownOccurrenceIds = ids(slots, OccurrenceSlotDto::occurrenceId);
        List<OccupiedSlot> occupancy = new ArrayList<>(own);
        occupancy.addAll(sharingRoomAndDate(own, ownOccurrenceIds));
        Map<Long, List<OverlapIssueDto>> overlaps = overlapsByOccurrence(occupancy,
                slot -> ownOccurrenceIds.contains(slot.occurrenceId()),
                ids -> Maps.byId(academicEventService.findByIds(ids), AcademicEventResponseDto::id));
        return new BoardInput(slots, eventById, matchingEventIds,
                loadBoard(slots, allocationByOccurrence, overlaps, key));
    }

    private List<OccupiedSlot> sharingRoomAndDate(List<OccupiedSlot> own, Set<Long> ownOccurrenceIds) {
        List<RoomDate> roomDates = own.stream()
                .map(slot -> new RoomDate(slot.classroomId(), slot.date()))
                .distinct()
                .toList();
        if (roomDates.isEmpty()) {
            return List.of();
        }
        List<Long> occurrenceIds = allocationRepository.findOccurrenceIdsAllocatedAt(
                        roomDates.stream().map(RoomDate::classroomId).toArray(Long[]::new),
                        roomDates.stream().map(RoomDate::date).toArray(LocalDate[]::new))
                .stream()
                .filter(id -> !ownOccurrenceIds.contains(id))
                .distinct()
                .toList();
        if (occurrenceIds.isEmpty()) {
            return List.of();
        }
        List<OccurrenceSlotDto> slots = shownOnBoard(occurrenceService.findSlots(occurrenceIds));
        return occupancy(slots, allocationsOf(slots));
    }

    private Map<Long, Allocation> allocationsOf(List<OccurrenceSlotDto> slots) {
        return Maps.byId(allocationRepository.findByOccurrenceIdIn(ids(slots, OccurrenceSlotDto::occurrenceId)),
                Allocation::getOccurrenceId);
    }

    private Board loadBoard(List<OccurrenceSlotDto> slots, Map<Long, Allocation> allocationByOccurrence,
                            Map<Long, List<OverlapIssueDto>> overlapsByOccurrence, OccurrenceBoardCache.Key key) {
        Set<Long> allocatedClassroomIds = allocationByOccurrence.values().stream()
                .map(Allocation::getClassroomId)
                .collect(Collectors.toSet());
        Set<Long> classroomIds = new HashSet<>(allocatedClassroomIds);
        slots.stream()
                .filter(o -> !allocationByOccurrence.containsKey(o.occurrenceId()))
                .map(OccurrenceSlotDto::previousClassroomId)
                .filter(Objects::nonNull)
                .forEach(classroomIds::add);

        return new Board(allocationByOccurrence,
                Maps.byId(classroomService.findByIdsIncludingDeactivated(classroomIds), ClassroomResponseDto::id),
                classroomService.findSubjectPermissions(allocatedClassroomIds),
                overlapsByOccurrence,
                key.scope(),
                key.buildingId() != null);
    }

    private static List<OccurrenceSlotDto> shownOnBoard(List<OccurrenceSlotDto> slots) {
        return slots.stream()
                .filter(o -> !(o.status() == OccurrenceStatus.ROOM_RELEASED
                        && o.releaseReason() == ReleaseReason.MIRROR_RETIRED))
                .toList();
    }

    private static Set<Long> matching(Map<Long, AcademicEventResponseDto> eventById, OccurrenceBoardCache.Key key) {
        return eventById.values().stream()
                .filter(e -> AcademicEventMatcher.matches(e, key.q(), key.dayOfWeek(), key.specialties()))
                .map(AcademicEventResponseDto::id)
                .collect(Collectors.toSet());
    }

    private static List<OccupiedSlot> occupancy(List<OccurrenceSlotDto> slots,
                                                Map<Long, Allocation> allocationByOccurrence) {
        return slots.stream()
                .filter(o -> allocationByOccurrence.containsKey(o.occurrenceId()))
                .map(o -> OccupiedSlot.from(allocationByOccurrence.get(o.occurrenceId()), o))
                .toList();
    }

    private static Map<Long, List<OverlapIssueDto>> overlapsByOccurrence(List<OccupiedSlot> occupancy,
            Predicate<OccupiedSlot> reported,
            Function<Set<Long>, Map<Long, AcademicEventResponseDto>> eventsById) {
        List<Clash> clashes = Clashes.within(
                        occupancy.stream().sorted(Comparator.comparing(OccupiedSlot::occurrenceId)).toList(),
                        slot -> List.of(new RoomDate(slot.classroomId(), slot.date())),
                        (a, b) -> !a.eventId().equals(b.eventId()),
                        (a, b, key) -> List.of(new Clash(a, b), new Clash(b, a)))
                .stream()
                .flatMap(List::stream)
                .filter(clash -> reported.test(clash.slot()))
                .toList();
        if (clashes.isEmpty()) {
            return Map.of();
        }
        Map<Long, AcademicEventResponseDto> eventById = eventsById.apply(clashes.stream()
                .map(clash -> clash.other().eventId())
                .collect(Collectors.toSet()));
        return clashes.stream()
                .map(clash -> new OverlapIssueDto(clash.slot().occurrenceId(), clash.slot().classroomId(),
                        eventById.get(clash.other().eventId())))
                .collect(Collectors.groupingBy(OverlapIssueDto::occurrenceId));
    }

    private static Optional<OccurrenceBoardDateDto> buildDate(List<OccurrenceSlotDto> group,
                                                              AcademicEventResponseDto event, Board board) {
        List<OccurrenceSlotDto> sorted = group.stream()
                .sorted(Comparator.comparing(OccurrenceSlotDto::roomSlot))
                .toList();
        List<OccurrenceSlotDto> visible = sorted.stream().filter(board::isVisible).toList();
        if (visible.isEmpty()) {
            return Optional.empty();
        }

        // Una liberada por baja de aula (CLASSROOM_DEACTIVATED) se reasigna directo: cuenta como sin aula.
        List<OccurrenceIssueDto> issues = new ArrayList<>();
        long missingRooms = sorted.stream()
                .filter(o -> !o.blocksAllocation() && board.allocationOf(o) == null)
                .count();
        if (missingRooms > 0) {
            issues.add(new UnallocatedIssueDto((int) missingRooms));
        }
        if (visible.stream().anyMatch(o -> board.allocationOf(o) != null)) {
            overcrowded(sorted, event, board).ifPresent(issues::add);
        }
        for (OccurrenceSlotDto slot : visible) {
            issues.addAll(board.overlapsByOccurrence().getOrDefault(slot.occurrenceId(), List.of()));
            notPermitted(slot, event, board).ifPresent(issues::add);
        }

        OccurrenceSlotDto first = sorted.getFirst();
        int requiredRooms = (int) sorted.stream().filter(o -> !o.blocksAllocation()).count();
        return Optional.of(new OccurrenceBoardDateDto(first.date(), first.startTime(), first.endTime(),
                first.isPast(), requiredRooms, visible.stream().map(board::toSlot).toList(), List.copyOf(issues)));
    }

    private static Optional<OccurrenceIssueDto> overcrowded(List<OccurrenceSlotDto> group,
                                                            AcademicEventResponseDto event, Board board) {
        List<ClassroomResponseDto> classrooms = group.stream()
                .map(board::allocationOf)
                .filter(Objects::nonNull)
                .map(Allocation::getClassroomId)
                .distinct()
                .map(board.classroomById()::get)
                .toList();
        if (classrooms.stream().anyMatch(c -> c == null || c.capacity() == null)) {
            return Optional.empty();
        }
        int enrolled = event.enrolled() != null ? event.enrolled() : 0;
        int capacity = classrooms.stream().mapToInt(ClassroomResponseDto::capacity).sum();
        int overcrowdedBy = Overcrowding.by(enrolled, capacity);
        return overcrowdedBy > 0
                ? Optional.of(new OvercrowdedIssueDto(enrolled, capacity, overcrowdedBy))
                : Optional.empty();
    }

    private static Optional<OccurrenceIssueDto> notPermitted(OccurrenceSlotDto slot, AcademicEventResponseDto event,
                                                             Board board) {
        Allocation allocation = board.allocationOf(slot);
        if (allocation == null || event.subject() == null) {
            return Optional.empty();
        }
        ClassroomSubjectPermissionDto permission = board.permissionByClassroom().get(allocation.getClassroomId());
        return permission != null && !permission.permits(event.subject().id())
                ? Optional.of(new NotPermittedIssueDto(slot.occurrenceId(), allocation.getClassroomId()))
                : Optional.empty();
    }

    private static OccurrenceBoardSummaryDto summarize(List<OccurrenceBoardDateDto> dates) {
        return new OccurrenceBoardSummaryDto(dates.size(),
                countWith(dates, OccurrenceIssueType.UNALLOCATED),
                countWith(dates, OccurrenceIssueType.RELEASED),
                countWith(dates, OccurrenceIssueType.OVERLAP),
                countWith(dates, OccurrenceIssueType.OVERCROWDED),
                countWith(dates, OccurrenceIssueType.NOT_PERMITTED));
    }

    private static int countWith(List<OccurrenceBoardDateDto> dates, OccurrenceIssueType type) {
        return (int) dates.stream().filter(d -> typesOf(d).contains(type)).count();
    }

    private static boolean matchesIssues(OccurrenceBoardDateDto date, Set<OccurrenceIssueType> issues) {
        return issues == null || issues.isEmpty() || !Collections.disjoint(typesOf(date), issues);
    }

    private static Set<OccurrenceIssueType> typesOf(OccurrenceBoardDateDto date) {
        Set<OccurrenceIssueType> types = EnumSet.noneOf(OccurrenceIssueType.class);
        date.issues().forEach(issue -> types.add(typeOf(issue)));
        if (date.slots().stream().anyMatch(s -> s.status() == OccurrenceStatus.ROOM_RELEASED)) {
            types.add(OccurrenceIssueType.RELEASED);
        }
        return types;
    }

    private static OccurrenceIssueType typeOf(OccurrenceIssueDto issue) {
        return switch (issue) {
            case UnallocatedIssueDto ignored -> OccurrenceIssueType.UNALLOCATED;
            case OvercrowdedIssueDto ignored -> OccurrenceIssueType.OVERCROWDED;
            case OverlapIssueDto ignored -> OccurrenceIssueType.OVERLAP;
            case NotPermittedIssueDto ignored -> OccurrenceIssueType.NOT_PERMITTED;
        };
    }

    private static Set<Long> ids(List<OccurrenceSlotDto> slots, Function<OccurrenceSlotDto, Long> id) {
        return slots.stream().map(id).filter(Objects::nonNull).collect(Collectors.toSet());
    }

    private record Clash(OccupiedSlot slot, OccupiedSlot other) {
    }

    private record BoardInput(List<OccurrenceSlotDto> slots, Map<Long, AcademicEventResponseDto> eventById,
                              Set<Long> matchingEventIds, Board board) {
    }

    private record Board(Map<Long, Allocation> allocationByOccurrence,
                         Map<Long, ClassroomResponseDto> classroomById,
                         Map<Long, ClassroomSubjectPermissionDto> permissionByClassroom,
                         Map<Long, List<OverlapIssueDto>> overlapsByOccurrence,
                         BuildingScope scope,
                         boolean onlyThatBuilding) {

        Allocation allocationOf(OccurrenceSlotDto slot) {
            return allocationByOccurrence.get(slot.occurrenceId());
        }

        boolean isVisible(OccurrenceSlotDto slot) {
            Allocation allocation = allocationOf(slot);
            if (allocation != null) {
                return inScopeOrUnknown(allocation.getClassroomId());
            }
            if (slot.status() == OccurrenceStatus.NEEDS_ROOM) {
                return !onlyThatBuilding;
            }
            return inScopeOrUnknown(slot.previousClassroomId());
        }

        OccurrenceBoardSlotDto toSlot(OccurrenceSlotDto slot) {
            Allocation allocation = allocationOf(slot);
            return new OccurrenceBoardSlotDto(slot.occurrenceId(), slot.roomSlot(), slot.status(),
                    slot.releaseReason(), slot.releaseNote(),
                    allocation == null ? null : toAllocation(allocation),
                    allocation == null ? previousClassroom(slot.previousClassroomId()) : null);
        }

        private boolean inScopeOrUnknown(Long classroomId) {
            ClassroomResponseDto classroom = classroomById.get(classroomId);
            return classroom == null ? !onlyThatBuilding : scope.allows(classroom.buildingId());
        }

        private OccurrenceBoardAllocationDto toAllocation(Allocation allocation) {
            ClassroomResponseDto c = classroomById.get(allocation.getClassroomId());
            if (c == null) {
                return new OccurrenceBoardAllocationDto(allocation.getId(), allocation.getClassroomId(),
                        null, null, null, null);
            }
            return new OccurrenceBoardAllocationDto(allocation.getId(), c.id(), c.roomNumber(), c.buildingId(),
                    c.buildingName(), c.capacity());
        }

        private OccurrenceBoardClassroomDto previousClassroom(Long classroomId) {
            ClassroomResponseDto c = classroomById.get(classroomId);
            if (c == null || !scope.allows(c.buildingId())) {
                return null;
            }
            return new OccurrenceBoardClassroomDto(c.id(), c.roomNumber(), c.buildingId(), c.buildingName(),
                    c.capacity(), c.unavailableReason());
        }
    }
}
