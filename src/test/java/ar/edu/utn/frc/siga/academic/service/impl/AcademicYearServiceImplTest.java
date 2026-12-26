package ar.edu.utn.frc.siga.academic.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.siga.academic.dto.request.CreateAcademicYearRequestDto;
import ar.edu.utn.frc.siga.academic.dto.response.AcademicYearResponseDto;
import ar.edu.utn.frc.siga.academic.dto.response.AcademicYearsResponseDto;
import ar.edu.utn.frc.siga.academic.exception.InvalidAcademicYearException;
import ar.edu.utn.frc.siga.academic.mapper.AcademicPeriodMapper;
import ar.edu.utn.frc.siga.academic.model.AcademicPeriod;
import ar.edu.utn.frc.siga.academic.model.AcademicYearStatus;
import ar.edu.utn.frc.siga.academic.repository.AcademicPeriodRepository;
import ar.edu.utn.frc.siga.academic.service.AcademicCalendar;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.context.ApplicationEventPublisher;

@DisplayName("AcademicYearService")
class AcademicYearServiceImplTest {

    private static final ZoneId ZONE = ZoneId.of("America/Argentina/Buenos_Aires");

    private final AcademicPeriodRepository repository = mock(AcademicPeriodRepository.class);

    @ParameterizedTest
    @DisplayName("ACAD-RN-03: el año vigente cambia cuando empieza el siguiente, no el 1 de enero")
    @CsvSource({"2026-12-20,2026,2027", "2027-01-15,2026,2027", "2027-03-14,2026,2027", "2027-03-15,2027,2028"})
    void currentYearChangesWhenTheNextStarts(LocalDate today, int current, int next) {
        when(repository.findAllActive()).thenReturn(List.of(
                annual(2025, LocalDate.of(2025, 3, 17)), annual(2026, LocalDate.of(2026, 3, 16)),
                annual(2027, LocalDate.of(2027, 3, 15))));

        AcademicYearsResponseDto result = serviceAt(today).findYears(null);

        assertThat(result.currentYear()).isEqualTo(current);
        assertThat(result.nextYear().year()).isEqualTo(next);
        assertThat(result.nextYear().loaded()).as("solo tiene el anual").isFalse();
        assertThat(result.years()).extracting(AcademicYearResponseDto::year).containsExactly(2027, 2026, 2025);
        assertThat(serviceAt(today).findYears(Set.of(AcademicYearStatus.PAST)).years())
                .extracting(AcademicYearResponseDto::year).allMatch(year -> year < current).contains(2025);
    }

    @Test
    @DisplayName("ACAD-RN-03: propone las fechas del vigente corridas 52 semanas, en el mismo día de la semana")
    void suggestsTheCurrentDatesMoved() {
        AcademicPeriod current = annual(2026, LocalDate.of(2026, 3, 16));
        current.setRecessStart(LocalDate.of(2026, 7, 4));
        current.setRecessEnd(LocalDate.of(2026, 8, 2));
        when(repository.findAllActive()).thenReturn(List.of(current));

        var defaults = serviceAt(LocalDate.of(2026, 12, 20)).findYears(null).nextYear().defaults();

        assertThat(defaults.startDate()).isEqualTo(LocalDate.of(2027, 3, 15));
        assertThat(defaults.recessStart()).isEqualTo(LocalDate.of(2027, 7, 3));
        assertThat(defaults.recessEnd()).isEqualTo(LocalDate.of(2027, 8, 1));
    }

    @Test
    @DisplayName("ACAD-RN-03: sin períodos no hay vigente y el siguiente es el año en curso")
    void withoutPeriods() {
        when(repository.findAllActive()).thenReturn(List.of());

        AcademicYearsResponseDto result = serviceAt(LocalDate.of(2026, 5, 2)).findYears(null);

        assertThat(result.currentYear()).isNull();
        assertThat(result.nextYear().year()).isEqualTo(2026);
        assertThat(result.nextYear().defaults().startDate()).isEqualTo(LocalDate.of(2026, 3, 1));
    }

    @ParameterizedTest
    @DisplayName("ACAD-RN-03: rechaza otro año, fechas fuera del año o de orden y un receso que no deja clases antes y después")
    @CsvSource({
            "2028, 2028-03-15, 2028-11-26, 2028-07-03, 2028-08-01, siguiente al vigente",
            "2026, 2026-03-15, 2026-11-26, 2026-07-03, 2026-08-01, siguiente al vigente",
            "2027, 2027-03-15, 2028-11-26, 2027-07-03, 2027-08-01, fechas de 2027",
            "2027, 2027-03-15, 2027-03-15, 2027-07-03, 2027-08-01, posterior a la de inicio",
            "2027, 2027-03-15, 2027-11-26, 2027-08-01, 2027-07-03, posterior a su inicio",
            "2027, 2027-03-15, 2027-11-26, 2027-03-15, 2027-08-01, dentro del período",
            "2027, 2027-03-15, 2027-11-26, 2027-07-03, 2027-11-26, dentro del período"})
    void rejectsInvalidYears(int year, LocalDate start, LocalDate end, LocalDate recessStart, LocalDate recessEnd, String message) {
        when(repository.findAllActive()).thenReturn(List.of(annual(2026, LocalDate.of(2026, 3, 16))));

        assertThatThrownBy(() -> serviceAt(LocalDate.of(2026, 12, 20))
                .create(new CreateAcademicYearRequestDto(year, start, end, recessStart, recessEnd)))
                .isInstanceOf(InvalidAcademicYearException.class).hasMessageContaining(message);
    }

    private AcademicYearServiceImpl serviceAt(LocalDate today) {
        AcademicCalendar calendar = mock(AcademicCalendar.class);
        when(calendar.excludedDays(any(), any())).thenReturn(List.of());
        return new AcademicYearServiceImpl(repository, mock(AcademicPeriodMapper.class), calendar,
                mock(ApplicationEventPublisher.class), Clock.fixed(today.atTime(9, 0).atZone(ZONE).toInstant(), ZONE));
    }

    private static AcademicPeriod annual(int year, LocalDate start) {
        return AcademicPeriod.builder().year(year).semester(0).startDate(start).endDate(LocalDate.of(year, 11, 27)).build();
    }
}
