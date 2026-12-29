package ar.edu.utn.frc.siga.buildingactivity.dto;

import ar.edu.utn.frc.siga.allocation.model.AllocationSource;
import ar.edu.utn.frc.siga.buildingactivity.model.BuildingActivityTab;
import java.time.LocalDate;

/** {@code from} and {@code to} are local days of the movement; a null field does not filter. */
public record BuildingActivityCriteria(BuildingActivityTab tab, String q, Long buildingId, LocalDate from, LocalDate to,
                                       AllocationSource source, String actor, Boolean seen) {

    public static BuildingActivityCriteria ofTab(BuildingActivityTab tab) {
        return new BuildingActivityCriteria(tab, null, null, null, null, null, null, null);
    }
}
