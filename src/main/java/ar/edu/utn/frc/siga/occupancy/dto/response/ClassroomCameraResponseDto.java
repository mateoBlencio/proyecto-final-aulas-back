package ar.edu.utn.frc.siga.occupancy.dto.response;

import ar.edu.utn.frc.siga.common.model.UnavailableReason;

import java.time.Instant;

public record ClassroomCameraResponseDto(
        Long classroomId,
        Integer roomNumber,
        Long buildingId,
        String buildingName,
        UnavailableReason unavailableReason,
        String maskedUrl,
        boolean connectionVerified,
        Instant urlUpdatedAt
) {}
