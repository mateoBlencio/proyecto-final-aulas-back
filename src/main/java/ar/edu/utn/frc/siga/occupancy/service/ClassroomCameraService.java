package ar.edu.utn.frc.siga.occupancy.service;

import ar.edu.utn.frc.siga.cameracount.dto.response.CameraCountHealthResponseDto;
import ar.edu.utn.frc.siga.occupancy.dto.request.ClassroomCameraRequestDto;
import ar.edu.utn.frc.siga.occupancy.dto.response.ClassroomCameraCountResponseDto;
import ar.edu.utn.frc.siga.occupancy.dto.response.ClassroomCameraResponseDto;

import java.util.List;

public interface ClassroomCameraService {

    ClassroomCameraResponseDto findByClassroomId(Long classroomId);

    List<ClassroomCameraResponseDto> findAll();

    ClassroomCameraResponseDto add(Long classroomId, ClassroomCameraRequestDto dto);

    ClassroomCameraResponseDto replace(Long classroomId, ClassroomCameraRequestDto dto);

    void delete(Long classroomId);

    ClassroomCameraCountResponseDto count(Long classroomId);

    CameraCountHealthResponseDto serviceHealth();
}
