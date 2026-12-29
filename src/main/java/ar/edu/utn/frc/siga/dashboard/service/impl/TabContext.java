package ar.edu.utn.frc.siga.dashboard.service.impl;

import ar.edu.utn.frc.siga.common.security.BuildingScope;
import ar.edu.utn.frc.siga.dashboard.model.ResolvedPeriod;
import java.util.Set;

/** {@code userScope}: what the user can read. {@code buildingId}: the one chosen, or the only one the user has. */
record TabContext(ResolvedPeriod period, BuildingScope userScope, Long buildingId) {

    /** What the figures are limited to. */
    BuildingScope scope() {
        return buildingId == null ? userScope : BuildingScope.of(Set.of(buildingId));
    }
}
