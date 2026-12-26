package ar.edu.utn.frc.siga.academic.service.impl;

import ar.edu.utn.frc.siga.academic.dto.request.CreateAcademicYearRequestDto;
import ar.edu.utn.frc.siga.academic.dto.response.AcademicYearResponseDto;
import ar.edu.utn.frc.siga.academic.dto.response.AcademicYearResponseDto.PeriodDto;
import ar.edu.utn.frc.siga.academic.dto.response.AcademicYearsResponseDto;
import ar.edu.utn.frc.siga.academic.dto.response.AcademicYearsResponseDto.DefaultsDto;
import ar.edu.utn.frc.siga.academic.dto.response.AcademicYearsResponseDto.NextYearDto;
import ar.edu.utn.frc.siga.academic.event.AcademicPeriodChanged;
import ar.edu.utn.frc.siga.academic.exception.AcademicYearAlreadyLoadedException;
import ar.edu.utn.frc.siga.academic.exception.InvalidAcademicYearException;
import ar.edu.utn.frc.siga.academic.mapper.AcademicPeriodMapper;
import ar.edu.utn.frc.siga.academic.model.AcademicPeriod;
import ar.edu.utn.frc.siga.academic.model.AcademicYearStatus;
import ar.edu.utn.frc.siga.academic.model.ExcludedDay;
import ar.edu.utn.frc.siga.academic.model.TermType;
import ar.edu.utn.frc.siga.academic.repository.AcademicPeriodRepository;
import ar.edu.utn.frc.siga.academic.service.AcademicCalendar;
import ar.edu.utn.frc.siga.academic.service.AcademicYearService;
import ar.edu.utn.frc.siga.audit.AuditOperation;
import java.time.Clock;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.NavigableMap;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Slf4j
@Service
@RequiredArgsConstructor
class AcademicYearServiceImpl implements AcademicYearService {

    private static final int WEEKS_IN_A_YEAR = 52;

    private final AcademicPeriodRepository repository;
    private final AcademicPeriodMapper mapper;
    private final AcademicCalendar calendar;
    private final ApplicationEventPublisher eventPublisher;
    private final Clock clock;

    @Override
    @Transactional(readOnly = true)
    public AcademicYearsResponseDto findYears(Set<AcademicYearStatus> statuses) {
        NavigableMap<Integer, List<AcademicPeriod>> byYear = activeByYear();
        Integer current = currentYear(byYear);
        List<AcademicYearResponseDto> years = byYear.descendingMap().entrySet().stream()
                .filter(entry -> statuses == null || statuses.isEmpty() || statuses.contains(statusOf(entry.getKey(), current)))
                .map(entry -> toDto(entry.getKey(), entry.getValue(), current))
                .toList();
        int next = nextYear(current);
        boolean loaded = isComplete(byYear.getOrDefault(next, List.of()));
        return new AcademicYearsResponseDto(current, years,
                new NextYearDto(next, loaded, loaded ? null : defaultsFor(next, byYear.getOrDefault(next - 1, List.of()))));
    }

    @Override
    @Transactional
    @AuditOperation(value = "Alta de año académico", subject = "AcademicPeriod")
    public AcademicYearResponseDto create(CreateAcademicYearRequestDto dto) {
        NavigableMap<Integer, List<AcademicPeriod>> byYear = activeByYear();
        Integer current = currentYear(byYear);
        validate(dto, nextYear(current), byYear);

        List<AcademicPeriod> periods = List.of(
                save(dto, TermType.ANUAL, dto.startDate(), dto.endDate()),
                save(dto, TermType.PRIMER_CUATRIMESTRE, dto.startDate(), dto.recessStart().minusDays(1)),
                save(dto, TermType.SEGUNDO_CUATRIMESTRE, dto.recessEnd().plusDays(1), dto.endDate()));

        log.info("Año académico cargado: year={}, inicio={}, fin={}", dto.year(), dto.startDate(), dto.endDate());
        return toDto(dto.year(), periods, current);
    }

    private static void validate(CreateAcademicYearRequestDto dto, int next,
                                 NavigableMap<Integer, List<AcademicPeriod>> byYear) {
        if (dto.year() != next) {
            throw new InvalidAcademicYearException("Solo se puede cargar el año siguiente al vigente: " + next + ".");
        }
        if (isComplete(byYear.getOrDefault(next, List.of()))) {
            throw new AcademicYearAlreadyLoadedException(next);
        }
        if (dto.startDate().getYear() != next || dto.endDate().getYear() != next) {
            throw new InvalidAcademicYearException("El inicio y el fin deben ser fechas de " + next + ".");
        }
        if (!dto.endDate().isAfter(dto.startDate())) {
            throw new InvalidAcademicYearException("La fecha de fin debe ser posterior a la de inicio.");
        }
        if (!dto.recessEnd().isAfter(dto.recessStart())) {
            throw new InvalidAcademicYearException("El fin del receso debe ser posterior a su inicio.");
        }
        if (!dto.recessStart().isAfter(dto.startDate()) || !dto.recessEnd().isBefore(dto.endDate())) {
            throw new InvalidAcademicYearException("El receso debe quedar dentro del período, con clases antes y después.");
        }
    }

    private AcademicPeriod save(CreateAcademicYearRequestDto dto, TermType term, LocalDate start, LocalDate end) {
        AcademicPeriod period = repository.findByYearAndSemester(dto.year(), term.getSemester()).orElse(null);
        boolean existed = period != null;
        if (!existed) {
            period = AcademicPeriod.builder().year(dto.year()).semester(term.getSemester()).build();
        }
        period.activate();
        period.setStartDate(start);
        period.setEndDate(end);
        if (term == TermType.ANUAL) {
            period.setRecessStart(dto.recessStart());
            period.setRecessEnd(dto.recessEnd());
        }
        AcademicPeriod saved = repository.save(period);
        if (existed) {
            eventPublisher.publishEvent(new AcademicPeriodChanged(saved.getId(), saved.getYear(), saved.getSemester(),
                    start, end, saved.getRecessStart(), saved.getRecessEnd()));
        }
        return saved;
    }

    private NavigableMap<Integer, List<AcademicPeriod>> activeByYear() {
        return repository.findAllActive().stream()
                .collect(Collectors.groupingBy(AcademicPeriod::getYear, TreeMap::new, Collectors.toList()));
    }

    private Integer currentYear(NavigableMap<Integer, List<AcademicPeriod>> byYear) {
        LocalDate today = LocalDate.now(clock);
        return byYear.descendingMap().entrySet().stream()
                .filter(entry -> entry.getValue().stream().anyMatch(period -> !startOf(period).isAfter(today)))
                .map(NavigableMap.Entry::getKey)
                .findFirst().orElse(null);
    }

    private int nextYear(Integer current) {
        return current == null ? LocalDate.now(clock).getYear() : current + 1;
    }

    private static LocalDate startOf(AcademicPeriod period) {
        return period.getStartDate() != null ? period.getStartDate() : LocalDate.of(period.getYear(), 3, 1);
    }

    private static AcademicYearStatus statusOf(int year, Integer current) {
        if (current == null || year > current) {
            return AcademicYearStatus.UPCOMING;
        }
        return year == current ? AcademicYearStatus.CURRENT : AcademicYearStatus.PAST;
    }

    private static boolean isComplete(List<AcademicPeriod> periods) {
        return periods.stream().map(AcademicPeriod::getSemester).distinct().count() == TermType.values().length;
    }

    private static DefaultsDto defaultsFor(int year, List<AcademicPeriod> previous) {
        AcademicPeriod annual = previous.stream()
                .filter(period -> period.getSemester() == TermType.ANUAL.getSemester()
                        && period.getStartDate() != null && period.getEndDate() != null)
                .findFirst().orElse(null);
        if (annual == null) {
            return new DefaultsDto(year, TermType.ANUAL.startDate(year), TermType.ANUAL.endDate(year), null, null);
        }
        return new DefaultsDto(year, moved(annual.getStartDate()), moved(annual.getEndDate()),
                moved(annual.getRecessStart()), moved(annual.getRecessEnd()));
    }

    private static LocalDate moved(LocalDate date) {
        return date == null ? null : date.plusWeeks(WEEKS_IN_A_YEAR);
    }

    private AcademicYearResponseDto toDto(int year, List<AcademicPeriod> periods, Integer current) {
        LocalDate today = LocalDate.now(clock);
        LocalDate from = periods.stream().map(AcademicPeriod::getStartDate).filter(Objects::nonNull).min(Comparator.naturalOrder()).orElse(null);
        LocalDate to = periods.stream().map(AcademicPeriod::getEndDate).filter(Objects::nonNull).max(Comparator.naturalOrder()).orElse(null);
        List<ExcludedDay> excluded = from == null || to == null ? List.of() : calendar.excludedDays(from, to);
        return new AcademicYearResponseDto(year, statusOf(year, current), isComplete(periods), periods.stream()
                .sorted(Comparator.comparing(AcademicPeriod::getSemester))
                .map(period -> new PeriodDto(mapper.toDto(period),
                        period.getStartDate() == null || period.getStartDate().isAfter(today), within(period, excluded)))
                .toList());
    }

    private static List<ExcludedDay> within(AcademicPeriod period, List<ExcludedDay> days) {
        if (period.getStartDate() == null || period.getEndDate() == null) {
            return List.of();
        }
        return days.stream()
                .filter(day -> !day.date().isBefore(period.getStartDate()) && !day.date().isAfter(period.getEndDate()))
                .toList();
    }
}
