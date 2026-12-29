package ar.edu.utn.frc.siga.dashboard.controller;

import ar.edu.utn.frc.siga.dashboard.dto.response.DashboardAllocationsResponseDto;
import ar.edu.utn.frc.siga.dashboard.dto.response.DashboardClassroomResponseDto;
import ar.edu.utn.frc.siga.dashboard.dto.response.DashboardOccupancyResponseDto;
import ar.edu.utn.frc.siga.dashboard.dto.response.DashboardRoomRequestsResponseDto;
import ar.edu.utn.frc.siga.dashboard.model.DashboardPeriodType;
import ar.edu.utn.frc.siga.dashboard.model.DashboardSelection;
import ar.edu.utn.frc.siga.dashboard.service.DashboardTabService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.time.LocalDate;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@Slf4j
@RestController
@RequestMapping("${siga.api.base-path}/dashboard")
@RequiredArgsConstructor
@Tag(name = "Tablero", description = "Indicadores de asignación de aulas, solicitudes e informes mensuales")
public class DashboardTabController {

    private static final String PERIOD = "El período se pide como en /dashboard/period, más WEEK con weekOf (de lunes "
            + "a sábado; por defecto, la semana en curso). ";

    private final DashboardTabService service;

    @GetMapping("/occupancy")
    @PreAuthorize("hasAuthority('PERM_DASHBOARD_READ')")
    @Operation(summary = "Tablero: uso de las aulas", description = PERIOD
            + "Ocupación por hora comparada con el período anterior (o con el campus, si un administrador elige un "
            + "edificio), por edificio y, con buildingId, por aula.")
    public ResponseEntity<DashboardOccupancyResponseDto> occupancy(
            @RequestParam(defaultValue = "TERM") DashboardPeriodType type,
            @RequestParam(required = false) Integer year,
            @RequestParam(required = false) Integer semester,
            @RequestParam(required = false) Integer years,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate weekOf,
            @RequestParam(required = false) Long buildingId) {
        log.debug("GET /v1/dashboard/occupancy?type={}&buildingId={}", type, buildingId);
        return ResponseEntity.ok(service.occupancy(
                new DashboardSelection(type, year, semester, years, weekOf, buildingId)));
    }

    @GetMapping("/occupancy/classrooms/{id}")
    @PreAuthorize("hasAuthority('PERM_DASHBOARD_READ')")
    @Operation(summary = "Tablero: detalle de un aula", description = PERIOD
            + "Ocupación por día de la semana y las clases que la usan.")
    public ResponseEntity<DashboardClassroomResponseDto> classroom(
            @PathVariable Long id,
            @RequestParam(defaultValue = "TERM") DashboardPeriodType type,
            @RequestParam(required = false) Integer year,
            @RequestParam(required = false) Integer semester,
            @RequestParam(required = false) Integer years,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate weekOf) {
        log.debug("GET /v1/dashboard/occupancy/classrooms/{}?type={}", id, type);
        return ResponseEntity.ok(service.classroom(id,
                new DashboardSelection(type, year, semester, years, weekOf, null)));
    }

    @GetMapping("/allocations")
    @PreAuthorize("hasAuthority('PERM_DASHBOARD_READ')")
    @Operation(summary = "Tablero: asignaciones", description = PERIOD
            + "Lo que hay que resolver en los próximos siete días, el estado de las asignaciones, los cambios de aula "
            + "hechos por personas y las horas liberadas.")
    public ResponseEntity<DashboardAllocationsResponseDto> allocations(
            @RequestParam(defaultValue = "TERM") DashboardPeriodType type,
            @RequestParam(required = false) Integer year,
            @RequestParam(required = false) Integer semester,
            @RequestParam(required = false) Integer years,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate weekOf,
            @RequestParam(required = false) Long buildingId) {
        log.debug("GET /v1/dashboard/allocations?type={}&buildingId={}", type, buildingId);
        return ResponseEntity.ok(service.allocations(
                new DashboardSelection(type, year, semester, years, weekOf, buildingId)));
    }

    @GetMapping("/room-requests/summary")
    @PreAuthorize("hasAuthority('PERM_DASHBOARD_READ')")
    @Operation(summary = "Tablero: solicitudes", description = PERIOD
            + "Pedidos recibidos en el período por estado, tipo y edificio, cuánto tardan en resolverse y qué "
            + "respondieron los docentes.")
    public ResponseEntity<DashboardRoomRequestsResponseDto> roomRequests(
            @RequestParam(defaultValue = "TERM") DashboardPeriodType type,
            @RequestParam(required = false) Integer year,
            @RequestParam(required = false) Integer semester,
            @RequestParam(required = false) Integer years,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate weekOf,
            @RequestParam(required = false) Long buildingId) {
        log.debug("GET /v1/dashboard/room-requests/summary?type={}&buildingId={}", type, buildingId);
        return ResponseEntity.ok(service.roomRequests(
                new DashboardSelection(type, year, semester, years, weekOf, buildingId)));
    }
}
