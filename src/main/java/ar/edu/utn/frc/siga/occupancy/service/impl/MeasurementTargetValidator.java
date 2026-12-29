package ar.edu.utn.frc.siga.occupancy.service.impl;

import ar.edu.utn.frc.siga.allocation.service.AllocationService;
import ar.edu.utn.frc.siga.common.util.Zones;
import ar.edu.utn.frc.siga.events.dto.response.OccurrenceSlotDto;
import ar.edu.utn.frc.siga.events.service.OccurrenceService;
import ar.edu.utn.frc.siga.occupancy.model.CameraMeasurement;
import ar.edu.utn.frc.siga.occupancy.repository.ClassroomCameraRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/** Una medición solo vale si la ocurrencia sigue en esa aula, con cámara y en el horario planificado. */
@Component
@RequiredArgsConstructor
class MeasurementTargetValidator {

    private final ClassroomCameraRepository cameraRepository;
    private final AllocationService allocationService;
    private final OccurrenceService occurrenceService;

    boolean isCurrent(CameraMeasurement measurement) {
        Long occurrenceId = measurement.getOccurrenceId();
        if (!cameraRepository.existsById(measurement.getClassroomId())) {
            return false;
        }
        Map<Long, Long> classrooms = allocationService.findClassroomIdsByOccurrences(List.of(occurrenceId));
        if (!measurement.getClassroomId().equals(classrooms.get(occurrenceId))) {
            return false;
        }
        List<OccurrenceSlotDto> slots = occurrenceService.findSlots(List.of(occurrenceId));
        if (slots.isEmpty()) {
            return false;
        }
        OccurrenceSlotDto slot = slots.get(0);
        List<Long> visible = occurrenceService.findVisibleSlotsByEvents(List.of(slot.eventId()), slot.date())
                .stream().map(OccurrenceSlotDto::occurrenceId).toList();
        if (!visible.contains(occurrenceId)) {
            return false;
        }
        Instant start = slot.date().atTime(slot.startTime()).atZone(Zones.LOCAL).toInstant();
        Instant end = slot.date().atTime(slot.endTime()).atZone(Zones.LOCAL).toInstant();
        return !measurement.getWindowStart().isBefore(start) && !measurement.getWindowEnd().isAfter(end);
    }
}
