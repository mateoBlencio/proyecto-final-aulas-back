package ar.edu.utn.frc.siga.allocation.service.impl;

import ar.edu.utn.frc.siga.academic.dto.response.AcademicPeriodResponseDto;
import ar.edu.utn.frc.siga.academic.service.AcademicPeriodService;
import ar.edu.utn.frc.siga.common.exception.InvalidDateRangeException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ConflictDateRangeTest {

    private static final LocalDate TODAY = LocalDate.now();

    @Mock
    private AcademicPeriodService academicPeriodService;

    @InjectMocks
    private ConflictDateRange dateRange;

    private void activePeriod(LocalDate start, LocalDate end) {
        when(academicPeriodService.findActive())
                .thenReturn(List.of(new AcademicPeriodResponseDto(2026, 0, start, end)));
    }

    @Test
    @DisplayName("sin fechas pedidas y con el último período ya terminado, busca los próximos seis meses")
    void resolve_withEveryPeriodFinished_looksSixMonthsAhead() {
        activePeriod(TODAY.minusMonths(9), TODAY.minusDays(9));

        ConflictDateRange.Range range = dateRange.resolve(null, null);

        assertThat(range).isEqualTo(new ConflictDateRange.Range(TODAY, TODAY.plusMonths(6)));
    }

    @Test
    @DisplayName("con un período en curso, llega hasta su fin")
    void resolve_withPeriodInProgress_endsWithThePeriod() {
        activePeriod(TODAY.minusMonths(2), TODAY.plusDays(20));

        assertThat(dateRange.resolve(null, null).to()).isEqualTo(TODAY.plusDays(20));
    }

    @Test
    @DisplayName("desde el inicio del período, conserva el período terminado completo")
    void resolveFromPeriodStart_withFinishedPeriod_keepsItsRange() {
        activePeriod(TODAY.minusMonths(9), TODAY.minusDays(9));

        assertThat(dateRange.resolveFromPeriodStart(null, null))
                .isEqualTo(new ConflictDateRange.Range(TODAY.minusMonths(9), TODAY.minusDays(9)));
    }

    @Test
    @DisplayName("un rango invertido pedido a mano se rechaza")
    void resolve_withExplicitInvertedRange_isRejected() {
        assertThatThrownBy(() -> dateRange.resolve(TODAY, TODAY.minusDays(1)))
                .isInstanceOf(InvalidDateRangeException.class);
    }
}
