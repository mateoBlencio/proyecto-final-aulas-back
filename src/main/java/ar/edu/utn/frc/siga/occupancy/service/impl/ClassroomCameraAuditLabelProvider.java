package ar.edu.utn.frc.siga.occupancy.service.impl;

import ar.edu.utn.frc.siga.audit.AuditLabelProvider;
import ar.edu.utn.frc.siga.audit.AuditedRecord;
import ar.edu.utn.frc.siga.common.util.Maps;
import ar.edu.utn.frc.siga.occupancy.model.ClassroomCamera;
import ar.edu.utn.frc.siga.space.dto.response.ClassroomResponseDto;
import ar.edu.utn.frc.siga.space.service.ClassroomService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

@Component
@RequiredArgsConstructor
class ClassroomCameraAuditLabelProvider implements AuditLabelProvider {

    private final ClassroomService classroomService;

    @Override
    public Class<?> entityType() {
        return ClassroomCamera.class;
    }

    @Override
    public Map<String, String> labels(List<AuditedRecord> records) {
        return build(records, false);
    }

    @Override
    public Map<String, String> summaryLabels(List<AuditedRecord> records) {
        return build(records, true);
    }

    private Map<String, String> build(List<AuditedRecord> records, boolean summary) {
        Set<Long> classroomIds = records.stream().map(record -> AuditedRecord.parseLong(record.recordId()))
                .filter(Objects::nonNull).collect(Collectors.toSet());
        if (classroomIds.isEmpty()) {
            return Map.of();
        }
        Map<Long, ClassroomResponseDto> classrooms = Maps.byId(
                classroomService.findByIdsIncludingDeactivated(classroomIds), ClassroomResponseDto::id);

        Map<String, String> labels = new HashMap<>();
        for (AuditedRecord record : records) {
            ClassroomResponseDto classroom = classrooms.get(AuditedRecord.parseLong(record.recordId()));
            if (classroom != null) {
                labels.put(record.recordId(), "Cámara del Aula " + classroom.roomNumber()
                        + (summary ? " (" + classroom.buildingName() + ")" : ", " + classroom.buildingName()));
            }
        }
        return labels;
    }
}
