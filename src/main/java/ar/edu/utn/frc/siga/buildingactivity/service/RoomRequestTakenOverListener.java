package ar.edu.utn.frc.siga.buildingactivity.service;

import ar.edu.utn.frc.siga.allocation.model.AllocationSource;
import ar.edu.utn.frc.siga.buildingactivity.model.BuildingActivity;
import ar.edu.utn.frc.siga.buildingactivity.model.BuildingActivityType;
import ar.edu.utn.frc.siga.buildingactivity.model.ClassroomRef;
import ar.edu.utn.frc.siga.buildingactivity.model.TakenOverItem;
import ar.edu.utn.frc.siga.buildingactivity.repository.BuildingActivityRepository;
import ar.edu.utn.frc.siga.buildingactivity.repository.BuildingActivityRowRepository;
import ar.edu.utn.frc.siga.roomrequest.event.RoomRequestItemTakenOver;
import ar.edu.utn.frc.siga.space.service.ClassroomService;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

/** Deja en Movimientos del edificio que perdió el pedido el retomado de Subsecretaría. El mail lo manda roomrequest. */
@Component
@RequiredArgsConstructor
class RoomRequestTakenOverListener {

    private final BuildingActivityRepository repository;
    private final BuildingActivityRowRepository rowRepository;
    private final ClassroomService classroomService;
    private final ObjectMapper objectMapper;

    @ApplicationModuleListener
    void on(RoomRequestItemTakenOver event) {
        if (repository.existsByOperationId(event.operationId())) return;
        TakenOverItem item = new TakenOverItem(event.itemId(), event.status(), event.teacherName(), event.eventLabel(),
                event.date(), event.startTime(), event.endTime(), classroom(event.fromClassroomId()),
                classroom(event.toClassroomId()));
        BuildingActivity saved = repository.saveAndFlush(BuildingActivity.builder()
                .type(BuildingActivityType.ROOM_REQUEST_TAKEN_OVER)
                .buildingId(event.buildingId())
                .buildingName(event.buildingName())
                .operationId(event.operationId())
                .actor(event.actor())
                .source(AllocationSource.MANUAL)
                .reason(event.reason())
                .occurredAt(event.occurredAt())
                .lines("[]")
                .roomRequestItem(objectMapper.writeValueAsString(item))
                .build());
        rowRepository.project(saved.getId());
    }

    private ClassroomRef classroom(Long classroomId) {
        if (classroomId == null) return null;
        return classroomService.findByIdsIncludingDeactivated(Set.of(classroomId)).stream().findFirst()
                .map(found -> new ClassroomRef(found.id(), found.roomNumber(), found.buildingId(), found.buildingName()))
                .orElse(null);
    }
}
