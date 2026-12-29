package ar.edu.utn.frc.siga.occupancy.dto.response;

import ar.edu.utn.frc.siga.cameracount.dto.response.CameraCountResponseDto;

public record ClassroomCameraCountResponseDto(
        Long classroomId,
        String maskedUrl,
        CameraCountResponseDto count
) {}
