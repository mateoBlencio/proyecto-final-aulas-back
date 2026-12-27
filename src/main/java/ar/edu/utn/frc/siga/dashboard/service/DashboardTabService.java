package ar.edu.utn.frc.siga.dashboard.service;

import ar.edu.utn.frc.siga.dashboard.dto.response.DashboardAllocationsResponseDto;
import ar.edu.utn.frc.siga.dashboard.dto.response.DashboardClassroomResponseDto;
import ar.edu.utn.frc.siga.dashboard.dto.response.DashboardOccupancyResponseDto;
import ar.edu.utn.frc.siga.dashboard.dto.response.DashboardRoomRequestsResponseDto;
import ar.edu.utn.frc.siga.dashboard.model.DashboardSelection;

/** One method per tab of the dashboard. Every answer is limited to the buildings the user can read. */
public interface DashboardTabService {

    DashboardOccupancyResponseDto occupancy(DashboardSelection selection);

    DashboardClassroomResponseDto classroom(Long classroomId, DashboardSelection selection);

    DashboardAllocationsResponseDto allocations(DashboardSelection selection);

    DashboardRoomRequestsResponseDto roomRequests(DashboardSelection selection);
}
