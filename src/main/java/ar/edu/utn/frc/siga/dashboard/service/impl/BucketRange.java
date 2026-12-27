package ar.edu.utn.frc.siga.dashboard.service.impl;

import ar.edu.utn.frc.siga.dashboard.dto.response.DashboardAllocationsResponseDto.Granularity;
import ar.edu.utn.frc.siga.dashboard.model.DashboardPeriodType;
import ar.edu.utn.frc.siga.dashboard.model.DateWindow;
import ar.edu.utn.frc.siga.dashboard.model.ResolvedPeriod;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;

/** One bar of a chart: a week, a month clipped to the period, or an academic year. */
record BucketRange(String key, LocalDate from, LocalDate to) {

    static Granularity granularity(DashboardPeriodType type) {
        return switch (type) {
            case WEEK -> Granularity.WEEK;
            case TERM, ACADEMIC_YEAR -> Granularity.MONTH;
            case LAST_YEARS -> Granularity.YEAR;
        };
    }

    static List<BucketRange> of(ResolvedPeriod period) {
        return switch (granularity(period.type())) {
            case WEEK -> List.of(new BucketRange(period.from().toString(), period.from(), period.periodEnd()));
            case MONTH -> months(period);
            case YEAR -> years(period);
        };
    }

    private static List<BucketRange> months(ResolvedPeriod period) {
        List<BucketRange> months = new ArrayList<>();
        YearMonth last = YearMonth.from(period.periodEnd());
        for (YearMonth month = YearMonth.from(period.periodStart()); !month.isAfter(last); month = month.plusMonths(1)) {
            LocalDate from = month.atDay(1).isBefore(period.periodStart()) ? period.periodStart() : month.atDay(1);
            LocalDate to = month.atEndOfMonth().isAfter(period.periodEnd()) ? period.periodEnd() : month.atEndOfMonth();
            months.add(new BucketRange(month.toString(), from, to));
        }
        return months;
    }

    private static List<BucketRange> years(ResolvedPeriod period) {
        List<BucketRange> years = new ArrayList<>();
        List<DateWindow> windows = period.windows();
        for (int i = 0; i < windows.size(); i++) {
            DateWindow window = windows.get(i);
            LocalDate to = i == windows.size() - 1 ? period.periodEnd() : window.to();
            years.add(new BucketRange(String.valueOf(window.from().getYear()), window.from(), to));
        }
        return years;
    }

    /** The bucket a date belongs to. The summer between two academic years belongs to the one that ended. */
    static BucketRange containing(List<BucketRange> buckets, LocalDate date) {
        BucketRange found = buckets.getFirst();
        for (BucketRange bucket : buckets) {
            if (!bucket.from().isAfter(date)) {
                found = bucket;
            }
        }
        return found;
    }
}
