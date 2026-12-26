package ar.edu.utn.frc.siga.buildingactivity.dto.response;

import ar.edu.utn.frc.siga.buildingactivity.model.BuildingActivityTab;
import java.util.List;

/** {@code count} is always the sum of the tabs. */
public record UnseenCountDto(long count, List<TabCount> tabs) {

    public record TabCount(BuildingActivityTab tab, long count) {
    }

    public static UnseenCountDto of(List<TabCount> tabs) {
        return new UnseenCountDto(tabs.stream().mapToLong(TabCount::count).sum(), tabs);
    }
}
