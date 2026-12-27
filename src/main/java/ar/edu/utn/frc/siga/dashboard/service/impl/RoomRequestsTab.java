package ar.edu.utn.frc.siga.dashboard.service.impl;

import ar.edu.utn.frc.siga.common.security.BuildingScope;
import ar.edu.utn.frc.siga.dashboard.dto.response.DashboardPeriodRangeDto;
import ar.edu.utn.frc.siga.dashboard.dto.response.DashboardRoomRequestsResponseDto;
import ar.edu.utn.frc.siga.dashboard.dto.response.DashboardRoomRequestsResponseDto.ClosedRequestsYearDto;
import ar.edu.utn.frc.siga.dashboard.dto.response.DashboardRoomRequestsResponseDto.ProposalAnswersDto;
import ar.edu.utn.frc.siga.dashboard.dto.response.DashboardRoomRequestsResponseDto.RequestBuildingCountDto;
import ar.edu.utn.frc.siga.dashboard.dto.response.DashboardRoomRequestsResponseDto.RequestRoutingDto;
import ar.edu.utn.frc.siga.dashboard.dto.response.DashboardRoomRequestsResponseDto.RequestStatusCountDto;
import ar.edu.utn.frc.siga.dashboard.dto.response.DashboardRoomRequestsResponseDto.RequestTypeCountDto;
import ar.edu.utn.frc.siga.dashboard.dto.response.DashboardRoomRequestsResponseDto.ResolutionTimeDto;
import ar.edu.utn.frc.siga.dashboard.model.BuildingRoomsRow;
import ar.edu.utn.frc.siga.dashboard.model.ClosedRequestsRow;
import ar.edu.utn.frc.siga.dashboard.model.DashboardRules;
import ar.edu.utn.frc.siga.dashboard.model.RoomRequestHistory;
import ar.edu.utn.frc.siga.dashboard.model.RoomRequestRow;
import ar.edu.utn.frc.siga.dashboard.repository.DashboardReadRepository;
import ar.edu.utn.frc.siga.dashboard.repository.DashboardTabRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.ToLongFunction;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** Tab "Solicitudes": the items received in the period, in the state they have today. */
@Component
@RequiredArgsConstructor
class RoomRequestsTab {

    private static final String NEW = "NEW";
    private static final String RESOLVED = "RESOLVED";
    private static final String EXPIRED = "EXPIRED";
    private static final List<String> STATUSES =
            List.of(NEW, "DERIVED_TO_BUILDING", "IN_EVALUATION", "NOTIFIED", RESOLVED, "CANCELLED", EXPIRED);
    private static final Set<String> PENDING = Set.of(NEW, "DERIVED_TO_BUILDING", "IN_EVALUATION", "NOTIFIED");
    private static final List<String> TYPES = List.of("ONE_TIME_ROOM_CHANGE", "REGULAR_ROOM_CHANGE",
            "PARTIAL_EXAM_IN_CLASS", "PARTIAL_EXAM_OFF_SCHEDULE", "FINAL_EXAM", "CONFERENCE", "OTHER");
    private static final int YEARS = 3;

    private final DashboardReadRepository readRepository;
    private final DashboardTabRepository repository;
    private final Clock clock;

    DashboardRoomRequestsResponseDto build(TabContext context) {
        BuildingScope scope = context.scope();
        List<RoomRequestRow> rows = repository.findRequests(context.period().from(), context.period().to(), scope);
        List<RoomRequestRow> pending = rows.stream().filter(row -> PENDING.contains(row.status())).toList();
        List<RoomRequestRow> resolved = rows.stream().filter(RoomRequestsTab::isResolved).toList();
        RoomRequestHistory history = repository.findHistory(rows.stream().map(RoomRequestRow::itemId).toList());

        return new DashboardRoomRequestsResponseDto(DashboardPeriodRangeDto.of(context.period()), context.buildingId(),
                rows.size(), pending.size(), rows.size() - pending.size(), byStatus(rows, scope),
                resolution(resolved),
                new ProposalAnswersDto(history.acceptedByDeadline() + history.confirmed() + history.reopened(),
                        history.acceptedByDeadline(), history.confirmed(), history.reopened()),
                byType(rows), byBuilding(rows, scope),
                new RequestRoutingDto(history.derived(), history.returned(), history.takenOver()),
                byYear(scope));
    }

    private static boolean isResolved(RoomRequestRow row) {
        return RESOLVED.equals(row.status()) && row.acceptedAt() != null;
    }

    private static List<RequestStatusCountDto> byStatus(List<RoomRequestRow> rows, BuildingScope scope) {
        Map<String, Long> counts = rows.stream()
                .collect(Collectors.groupingBy(RoomRequestRow::status, Collectors.counting()));
        return STATUSES.stream()
                .filter(status -> scope.isUnrestricted() || !NEW.equals(status))
                .map(status -> new RequestStatusCountDto(status, counts.getOrDefault(status, 0L).intValue()))
                .toList();
    }

    private static ResolutionTimeDto resolution(List<RoomRequestRow> resolved) {
        Double total = averageDays(resolved, row -> minutes(row.createdAt(), row.acceptedAt()));
        Double toNotify = averageDays(resolved, row -> minutes(row.createdAt(), notifiedAt(row)));
        return new ResolutionTimeDto(resolved.size(), total, toNotify,
                total == null ? null : DashboardRules.round1(total - toNotify));
    }

    private static Instant notifiedAt(RoomRequestRow row) {
        return row.notifiedAt() == null ? row.acceptedAt() : row.notifiedAt();
    }

    private static List<RequestTypeCountDto> byType(List<RoomRequestRow> rows) {
        Map<String, List<RoomRequestRow>> byType = rows.stream().collect(Collectors.groupingBy(RoomRequestRow::type));
        return TYPES.stream().map(type -> {
            List<RoomRequestRow> ofType = byType.getOrDefault(type, List.of());
            return new RequestTypeCountDto(type, ofType.size(),
                    averageDays(ofType.stream().filter(RoomRequestsTab::isResolved).toList(),
                            row -> minutes(row.createdAt(), row.acceptedAt())));
        }).toList();
    }

    private List<RequestBuildingCountDto> byBuilding(List<RoomRequestRow> rows, BuildingScope scope) {
        List<RequestBuildingCountDto> result = new ArrayList<>();
        for (BuildingRoomsRow building : readRepository.findBuildings(scope)) {
            result.add(building(building.buildingId(), building.code(), building.name(), rows));
        }
        if (scope.isUnrestricted()) {
            Set<Long> listed = result.stream().map(RequestBuildingCountDto::buildingId).collect(Collectors.toSet());
            result.add(building(null, null, null, rows.stream()
                    .filter(row -> !listed.contains(row.buildingId())).map(RoomRequestsTab::withoutBuilding).toList()));
        }
        return result;
    }

    /** Items of a deactivated building go with the ones nobody derived, so the rows add up to the totals. */
    private static RoomRequestRow withoutBuilding(RoomRequestRow row) {
        return new RoomRequestRow(row.itemId(), row.type(), row.status(), null, row.eventId(), row.createdAt(),
                row.notifiedAt(), row.acceptedAt());
    }

    private RequestBuildingCountDto building(Long id, Integer code, String name, List<RoomRequestRow> rows) {
        List<RoomRequestRow> own = rows.stream().filter(row -> Objects.equals(row.buildingId(), id)).toList();
        List<RoomRequestRow> pending = own.stream().filter(row -> PENDING.contains(row.status())).toList();
        Long oldest = pending.stream().map(RoomRequestRow::createdAt).min(Instant::compareTo)
                .map(created -> Duration.between(created, clock.instant()).toDays()).orElse(null);
        return new RequestBuildingCountDto(id, code, name, pending.size(), oldest,
                count(own, RESOLVED), count(own, EXPIRED));
    }

    private static int count(List<RoomRequestRow> rows, String status) {
        return (int) rows.stream().filter(row -> status.equals(row.status())).count();
    }

    private List<ClosedRequestsYearDto> byYear(BuildingScope scope) {
        int current = LocalDate.now(clock).getYear();
        Map<Integer, ClosedRequestsRow> closed = repository.countClosedByYear(current - YEARS + 1, scope).stream()
                .collect(Collectors.toMap(ClosedRequestsRow::year, row -> row));
        return IntStream.rangeClosed(current - YEARS + 1, current)
                .mapToObj(year -> closed.getOrDefault(year, new ClosedRequestsRow(year, 0, 0)))
                .map(row -> new ClosedRequestsYearDto(row.year(), row.resolved(), row.expired()))
                .toList();
    }

    private static Double averageDays(List<RoomRequestRow> rows, ToLongFunction<RoomRequestRow> minutes) {
        return rows.isEmpty() ? null
                : DashboardRules.round1(rows.stream().mapToLong(minutes).average().orElse(0) / Duration.ofDays(1).toMinutes());
    }

    private static long minutes(Instant from, Instant to) {
        return Math.max(0, Duration.between(from, to).toMinutes());
    }
}
