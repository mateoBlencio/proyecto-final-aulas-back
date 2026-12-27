package ar.edu.utn.frc.siga.dashboard.service.impl;

import ar.edu.utn.frc.siga.dashboard.dto.response.DashboardClassroomResponseDto;
import ar.edu.utn.frc.siga.dashboard.dto.response.DashboardClassroomResponseDto.ClassroomClassDto;
import ar.edu.utn.frc.siga.dashboard.dto.response.DashboardClassroomResponseDto.WeekdayOccupancyDto;
import ar.edu.utn.frc.siga.dashboard.dto.response.DashboardOccupancyResponseDto;
import ar.edu.utn.frc.siga.dashboard.dto.response.DashboardOccupancyResponseDto.BuildingOccupancyRowDto;
import ar.edu.utn.frc.siga.dashboard.dto.response.DashboardOccupancyResponseDto.ClassroomOccupancyRowDto;
import ar.edu.utn.frc.siga.dashboard.dto.response.DashboardOccupancyResponseDto.ComparisonKind;
import ar.edu.utn.frc.siga.dashboard.dto.response.DashboardOccupancyResponseDto.HourPercentDto;
import ar.edu.utn.frc.siga.dashboard.dto.response.DashboardOccupancyResponseDto.OccupancyComparisonDto;
import ar.edu.utn.frc.siga.dashboard.dto.response.DashboardOccupancyResponseDto.OccupancySummaryDto;
import ar.edu.utn.frc.siga.dashboard.dto.response.DashboardPeriodRangeDto;
import ar.edu.utn.frc.siga.dashboard.model.AllocationUnitRow;
import ar.edu.utn.frc.siga.dashboard.model.Availability;
import ar.edu.utn.frc.siga.dashboard.model.BuildingRoomsRow;
import ar.edu.utn.frc.siga.dashboard.model.ClassroomRow;
import ar.edu.utn.frc.siga.dashboard.model.DashboardParameters;
import ar.edu.utn.frc.siga.dashboard.model.DashboardPeriodType;
import ar.edu.utn.frc.siga.dashboard.model.DashboardRules;
import ar.edu.utn.frc.siga.dashboard.model.DateWindow;
import ar.edu.utn.frc.siga.dashboard.model.EventRow;
import ar.edu.utn.frc.siga.dashboard.model.PeriodMetrics;
import ar.edu.utn.frc.siga.dashboard.model.ResolvedPeriod;
import ar.edu.utn.frc.siga.dashboard.model.ScopeMetrics;
import ar.edu.utn.frc.siga.dashboard.repository.DashboardTabRepository;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** Tab "Aulas": how full the rooms are, compared with the previous period or with the campus. */
@Component
@RequiredArgsConstructor
class OccupancyTab {

    private final DashboardMetricsService metricsService;
    private final DashboardPeriodResolver periodResolver;
    private final DashboardTabRepository repository;
    private final AvailabilityCalendar availabilityCalendar;
    private final DashboardParametersProvider parametersProvider;

    DashboardOccupancyResponseDto build(TabContext context) {
        RoomUsage usage = new RoomUsage();
        PeriodMetrics metrics = null;
        for (DateWindow window : context.period().windows()) {
            PeriodMetrics part = metricsService.compute(window.from(), window.to(), context.userScope());
            usage.add(part.units(), part.parameters());
            metrics = metrics == null ? part : DashboardMetricsService.add(metrics, part);
        }
        ScopeMetrics shown = shown(metrics, context);
        long minutesPerRoom = (long) metrics.availability().availableDays().size() * bandMinutes(metrics.parameters());

        return new DashboardOccupancyResponseDto(DashboardPeriodRangeDto.of(context.period()), context.buildingId(),
                summary(shown), DashboardDtoMapper.excludedDays(metrics.availability()),
                profile(shown, metrics.parameters()), comparison(context, metrics),
                buildings(metrics, usage), classrooms(context.buildingId(), usage, minutesPerRoom));
    }

    private static ScopeMetrics shown(PeriodMetrics metrics, TabContext context) {
        return context.buildingId() == null ? metrics.campus() : metrics.byBuilding().get(context.buildingId());
    }

    private static OccupancySummaryDto summary(ScopeMetrics m) {
        return new OccupancySummaryDto(DashboardRules.percent(m.occupiedRoomMinutes(), m.availableRoomMinutes()),
                DashboardRules.hours(m.occupiedRoomMinutes()),
                DashboardRules.hours(m.availableRoomMinutes() - m.occupiedRoomMinutes()),
                DashboardRules.hours(m.availableRoomMinutes()), m.roomCount(), m.availableDays());
    }

    private static List<HourPercentDto> profile(ScopeMetrics m, DashboardParameters parameters) {
        return DashboardDtoMapper.hourlyProfile(m, parameters).stream()
                .map(slot -> new HourPercentDto(slot.hour(), slot.occupancyPercent()))
                .toList();
    }

    private OccupancyComparisonDto comparison(TabContext context, PeriodMetrics metrics) {
        if (context.period().type() == DashboardPeriodType.LAST_YEARS) {
            return null;
        }
        if (context.userScope().isUnrestricted() && context.buildingId() != null) {
            return new OccupancyComparisonDto(ComparisonKind.CAMPUS, context.period().from(), context.period().to(),
                    profile(metrics.campus(), metrics.parameters()));
        }
        return periodResolver.previous(context.period())
                .map(window -> previous(window, context))
                .orElse(null);
    }

    private OccupancyComparisonDto previous(DateWindow window, TabContext context) {
        PeriodMetrics metrics = metricsService.compute(window.from(), window.to(), context.scope());
        if (metrics.units().stream().noneMatch(unit -> context.scope().allows(unit.buildingId()))) {
            return null;
        }
        return new OccupancyComparisonDto(ComparisonKind.PREVIOUS_PERIOD, window.from(), window.to(),
                profile(metrics.campus(), metrics.parameters()));
    }

    private static List<BuildingOccupancyRowDto> buildings(PeriodMetrics metrics, RoomUsage usage) {
        return metrics.buildings().stream().map(b -> building(b, metrics.byBuilding().get(b.buildingId()), usage)).toList();
    }

    private static BuildingOccupancyRowDto building(BuildingRoomsRow b, ScopeMetrics m, RoomUsage usage) {
        RoomUsage.Totals totals = usage.ofBuilding(b.buildingId());
        return new BuildingOccupancyRowDto(b.buildingId(), b.code(), b.name(), m.roomCount(),
                DashboardRules.percent(m.occupiedRoomMinutes(), m.availableRoomMinutes()),
                DashboardRules.hours(m.availableRoomMinutes() - m.occupiedRoomMinutes()),
                totals.seatUsagePercent(), totals.conflictClasses());
    }

    private List<ClassroomOccupancyRowDto> classrooms(Long buildingId, RoomUsage usage, long minutesPerRoom) {
        if (buildingId == null) {
            return null;
        }
        return repository.findClassrooms(buildingId).stream().map(room -> {
            RoomUsage.Totals totals = usage.ofClassroom(room.id());
            return new ClassroomOccupancyRowDto(room.id(), room.roomNumber(), room.capacity(),
                    DashboardRules.percent(totals.occupiedMinutes(), minutesPerRoom),
                    DashboardRules.hours(minutesPerRoom - totals.occupiedMinutes()),
                    totals.seatUsagePercent(), totals.conflictClasses());
        }).toList();
    }

    DashboardClassroomResponseDto classroom(ClassroomRow classroom, ResolvedPeriod period) {
        DashboardParameters parameters = parametersProvider.current();
        Map<DayOfWeek, Long> daysByWeekday = new EnumMap<>(DayOfWeek.class);
        Map<LocalDate, List<AllocationUnitRow>> unitsByDate = new LinkedHashMap<>();
        Map<Long, AllocationUnitRow> unitByEvent = new LinkedHashMap<>();
        for (DateWindow window : period.windows()) {
            Availability availability = availabilityCalendar.resolve(window.from(), window.to());
            availability.availableDays().forEach(day -> daysByWeekday.merge(day.getDayOfWeek(), 1L, Long::sum));
            for (AllocationUnitRow unit : repository.findUnitsOfClassroom(classroom.id(), window.from(), window.to())) {
                unitByEvent.putIfAbsent(unit.eventId(), unit);
                if (availability.availableDays().contains(unit.date())) {
                    unitsByDate.computeIfAbsent(unit.date(), k -> new ArrayList<>()).add(unit);
                }
            }
        }
        Map<DayOfWeek, Long> occupied = unitsByDate.entrySet().stream().collect(Collectors.groupingBy(
                e -> e.getKey().getDayOfWeek(),
                Collectors.summingLong(e -> DashboardCalculator.occupiedMinutes(e.getValue(), parameters))));
        List<WeekdayOccupancyDto> byWeekday = Arrays.stream(DayOfWeek.values())
                .filter(day -> day != DayOfWeek.SUNDAY)
                .map(day -> new WeekdayOccupancyDto(day, DashboardRules.percent(occupied.getOrDefault(day, 0L),
                        daysByWeekday.getOrDefault(day, 0L) * bandMinutes(parameters))))
                .toList();
        List<ClassroomClassDto> classes = classes(unitByEvent);
        return new DashboardClassroomResponseDto(DashboardPeriodRangeDto.of(period), classroom.id(),
                classroom.roomNumber(), classroom.capacity(), byWeekday, classes.size(), classes);
    }

    private List<ClassroomClassDto> classes(Map<Long, AllocationUnitRow> unitByEvent) {
        return repository.findEvents(unitByEvent.keySet()).stream()
                .map(event -> toClass(event, unitByEvent.get(event.id())))
                .sorted(Comparator.comparing(ClassroomClassDto::dayOfWeek).thenComparing(ClassroomClassDto::startTime)
                        .thenComparing(ClassroomClassDto::label))
                .toList();
    }

    private static ClassroomClassDto toClass(EventRow event, AllocationUnitRow unit) {
        return new ClassroomClassDto(event.id(), event.label(), unit.date().getDayOfWeek(), unit.startTime(),
                unit.endTime(), unit.enrolled(), event.date());
    }

    private static int bandMinutes(DashboardParameters parameters) {
        return parameters.endMinute() - parameters.startMinute();
    }
}
