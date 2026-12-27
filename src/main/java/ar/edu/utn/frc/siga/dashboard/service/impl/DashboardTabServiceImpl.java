package ar.edu.utn.frc.siga.dashboard.service.impl;

import ar.edu.utn.frc.siga.common.exception.ResourceNotFoundException;
import ar.edu.utn.frc.siga.common.security.BuildingScope;
import ar.edu.utn.frc.siga.common.security.BuildingScopeResolver;
import ar.edu.utn.frc.siga.common.security.Permission;
import ar.edu.utn.frc.siga.dashboard.dto.response.DashboardAllocationsResponseDto;
import ar.edu.utn.frc.siga.dashboard.dto.response.DashboardClassroomResponseDto;
import ar.edu.utn.frc.siga.dashboard.dto.response.DashboardOccupancyResponseDto;
import ar.edu.utn.frc.siga.dashboard.dto.response.DashboardRoomRequestsResponseDto;
import ar.edu.utn.frc.siga.dashboard.model.ClassroomRow;
import ar.edu.utn.frc.siga.dashboard.model.DashboardSelection;
import ar.edu.utn.frc.siga.dashboard.repository.DashboardReadRepository;
import ar.edu.utn.frc.siga.dashboard.repository.DashboardTabRepository;
import ar.edu.utn.frc.siga.dashboard.service.DashboardTabService;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
@RequiredArgsConstructor
public class DashboardTabServiceImpl implements DashboardTabService {

    private final BuildingScopeResolver buildingScopeResolver;
    private final DashboardPeriodResolver periodResolver;
    private final DashboardReadRepository readRepository;
    private final DashboardTabRepository tabRepository;
    private final OccupancyTab occupancyTab;
    private final AllocationsTab allocationsTab;
    private final RoomRequestsTab roomRequestsTab;

    @Override
    public DashboardOccupancyResponseDto occupancy(DashboardSelection selection) {
        return occupancyTab.build(context(selection));
    }

    @Override
    public DashboardClassroomResponseDto classroom(Long classroomId, DashboardSelection selection) {
        ClassroomRow classroom = tabRepository.findClassroom(classroomId)
                .orElseThrow(() -> ResourceNotFoundException.of("Classroom", classroomId));
        buildingScopeResolver.requireAccess(Permission.DASHBOARD_READ, classroom.buildingId());
        return occupancyTab.classroom(classroom, periodResolver.resolve(selection));
    }

    @Override
    public DashboardAllocationsResponseDto allocations(DashboardSelection selection) {
        return allocationsTab.build(context(selection));
    }

    @Override
    public DashboardRoomRequestsResponseDto roomRequests(DashboardSelection selection) {
        return roomRequestsTab.build(context(selection));
    }

    private TabContext context(DashboardSelection selection) {
        BuildingScope userScope = buildingScopeResolver.scopeFor(Permission.DASHBOARD_READ);
        Long buildingId = selection.buildingId();
        if (buildingId != null) {
            buildingScopeResolver.requireAccess(Permission.DASHBOARD_READ, buildingId);
            if (readRepository.findBuildings(BuildingScope.of(Set.of(buildingId))).isEmpty()) {
                throw ResourceNotFoundException.of("Building", buildingId);
            }
        } else if (!userScope.isUnrestricted() && userScope.buildingIds().size() == 1) {
            buildingId = userScope.buildingIds().iterator().next();
        }
        return new TabContext(periodResolver.resolve(selection), userScope, buildingId);
    }
}
