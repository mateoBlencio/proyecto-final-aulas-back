package ar.edu.utn.frc.siga.occupancy.service.impl;

import ar.edu.utn.frc.siga.audit.AuditOperation;
import ar.edu.utn.frc.siga.cameracount.client.RtspUrls;
import ar.edu.utn.frc.siga.cameracount.dto.response.CameraCountHealthResponseDto;
import ar.edu.utn.frc.siga.cameracount.dto.response.CameraCountResponseDto;
import ar.edu.utn.frc.siga.cameracount.dto.response.CameraProbeResponseDto;
import ar.edu.utn.frc.siga.cameracount.exception.CameraCountFailedException;
import ar.edu.utn.frc.siga.cameracount.exception.CameraCountUnavailableException;
import ar.edu.utn.frc.siga.cameracount.exception.InvalidCameraUrlException;
import ar.edu.utn.frc.siga.cameracount.service.CameraCountService;
import ar.edu.utn.frc.siga.common.exception.ResourceNotFoundException;
import ar.edu.utn.frc.siga.common.exception.SigaAppException;
import ar.edu.utn.frc.siga.common.security.BuildingScope;
import ar.edu.utn.frc.siga.common.security.BuildingScopeResolver;
import ar.edu.utn.frc.siga.common.security.Permission;
import ar.edu.utn.frc.siga.common.util.Maps;
import ar.edu.utn.frc.siga.occupancy.dto.request.ClassroomCameraRequestDto;
import ar.edu.utn.frc.siga.occupancy.dto.response.ClassroomCameraCountResponseDto;
import ar.edu.utn.frc.siga.occupancy.dto.response.ClassroomCameraResponseDto;
import ar.edu.utn.frc.siga.occupancy.exception.CameraNotConnectingException;
import ar.edu.utn.frc.siga.occupancy.exception.CameraUrlUnreadableException;
import ar.edu.utn.frc.siga.occupancy.exception.CameraProbeUnavailableException;
import ar.edu.utn.frc.siga.occupancy.exception.ClassroomCameraAlreadyExistsException;
import ar.edu.utn.frc.siga.occupancy.exception.ClassroomUnavailableForCameraException;
import ar.edu.utn.frc.siga.occupancy.model.ClassroomCamera;
import ar.edu.utn.frc.siga.occupancy.repository.ClassroomCameraRepository;
import ar.edu.utn.frc.siga.occupancy.service.ClassroomCameraService;
import ar.edu.utn.frc.siga.occupancy.service.MeasurementPlanningService;
import ar.edu.utn.frc.siga.settings.api.SettingsReader;
import ar.edu.utn.frc.siga.settings.model.SettingKey;
import ar.edu.utn.frc.siga.space.dto.response.ClassroomResponseDto;
import ar.edu.utn.frc.siga.space.service.ClassroomService;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

@Service
class ClassroomCameraServiceImpl implements ClassroomCameraService {

    private static final String SUBJECT = "ClassroomCamera";
    private static final String UNREADABLE = "***";

    private final ClassroomCameraRepository cameraRepository;
    private final ClassroomService classroomService;
    private final CameraCountService cameraCountService;
    private final BuildingScopeResolver scopeResolver;
    private final CameraUrlCipher cipher;
    private final MeasurementPlanningService planningService;
    private final SettingsReader settingsReader;
    private final Clock clock;
    private final TransactionTemplate transactionTemplate;

    ClassroomCameraServiceImpl(ClassroomCameraRepository cameraRepository, ClassroomService classroomService,
                               CameraCountService cameraCountService, BuildingScopeResolver scopeResolver,
                               CameraUrlCipher cipher, MeasurementPlanningService planningService,
                               SettingsReader settingsReader, Clock clock, PlatformTransactionManager transactionManager) {
        this.cameraRepository = cameraRepository;
        this.classroomService = classroomService;
        this.cameraCountService = cameraCountService;
        this.scopeResolver = scopeResolver;
        this.cipher = cipher;
        this.planningService = planningService;
        this.settingsReader = settingsReader;
        this.clock = clock;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
    }

    @Override
    @Transactional(readOnly = true)
    public ClassroomCameraResponseDto findByClassroomId(Long classroomId) {
        ClassroomResponseDto classroom = requireClassroom(classroomId, Permission.CLASSROOM_CAMERA_READ);
        return toResponse(requireCamera(classroomId), classroom);
    }

    @Override
    @Transactional(readOnly = true)
    public List<ClassroomCameraResponseDto> findAll() {
        List<ClassroomCamera> cameras = cameraRepository.findAll();
        if (cameras.isEmpty()) {
            return List.of();
        }
        Map<Long, ClassroomResponseDto> classrooms = Maps.byId(
                classroomService.findByIdsIncludingDeactivated(
                        cameras.stream().map(ClassroomCamera::getClassroomId).toList()),
                ClassroomResponseDto::id);
        BuildingScope scope = scopeResolver.scopeFor(Permission.CLASSROOM_CAMERA_READ);
        return cameras.stream()
                .filter(camera -> scope.allows(classrooms.get(camera.getClassroomId()).buildingId()))
                .map(camera -> toResponse(camera, classrooms.get(camera.getClassroomId())))
                .sorted(Comparator.comparing(ClassroomCameraResponseDto::buildingName)
                        .thenComparing(ClassroomCameraResponseDto::roomNumber))
                .toList();
    }

    @Override
    @AuditOperation(value = "Alta de cámara de aula", subject = SUBJECT)
    public ClassroomCameraResponseDto add(Long classroomId, ClassroomCameraRequestDto dto) {
        requireAvailableClassroom(classroomId);
        requireNoCamera(classroomId);
        boolean verified = probe(dto);
        String encryptedUrl = cipher.encrypt(classroomId, dto.rtspUrl());
        return transactionTemplate.execute(status -> {
            ClassroomResponseDto classroom = requireAvailableClassroom(classroomId);
            requireNoCamera(classroomId);
            ClassroomCamera camera;
            try {
                camera = cameraRepository.saveAndFlush(ClassroomCamera.builder()
                        .classroomId(classroomId)
                        .encryptedUrl(encryptedUrl)
                        .maskedUrl(RtspUrls.mask(dto.rtspUrl()))
                        .connectionVerified(verified)
                        .urlUpdatedAt(clock.instant())
                        .build());
            } catch (DataIntegrityViolationException e) {
                // Otra alta ganó entre el control y el insert.
                throw new ClassroomCameraAlreadyExistsException(classroomId);
            }
            planningService.planClassroom(classroomId);
            return toResponse(camera, classroom);
        });
    }

    @Override
    @AuditOperation(value = "Edición de cámara de aula", subject = SUBJECT)
    public ClassroomCameraResponseDto replace(Long classroomId, ClassroomCameraRequestDto dto) {
        requireAvailableClassroom(classroomId);
        requireCamera(classroomId);
        boolean verified = probe(dto);
        String encryptedUrl = cipher.encrypt(classroomId, dto.rtspUrl());
        return transactionTemplate.execute(status -> {
            ClassroomResponseDto classroom = requireAvailableClassroom(classroomId);
            ClassroomCamera camera = requireCamera(classroomId);
            camera.replaceUrl(encryptedUrl, RtspUrls.mask(dto.rtspUrl()), verified, clock.instant());
            return toResponse(cameraRepository.saveAndFlush(camera), classroom);
        });
    }

    @Override
    @Transactional
    @AuditOperation(value = "Baja de cámara de aula", subject = SUBJECT)
    public void delete(Long classroomId) {
        requireClassroom(classroomId, Permission.CLASSROOM_CAMERA_MANAGE);
        cameraRepository.delete(requireCamera(classroomId));
        planningService.discardClassroom(classroomId);
    }

    // Sin transacción: el conteo tarda hasta 90 s y no escribe nada.
    @Override
    public ClassroomCameraCountResponseDto count(Long classroomId) {
        requireClassroom(classroomId, Permission.CLASSROOM_CAMERA_MANAGE);
        ClassroomCamera camera = requireCamera(classroomId);
        String url;
        try {
            url = cipher.decrypt(classroomId, camera.getEncryptedUrl());
        } catch (IllegalStateException e) {
            throw new CameraUrlUnreadableException(classroomId);
        }
        CameraCountResponseDto result = cameraCountService.count(url,
                settingsReader.getInt(SettingKey.OCCUPANCY_MEASUREMENT_SAMPLES), "manual-" + classroomId);
        return new ClassroomCameraCountResponseDto(classroomId, camera.getMaskedUrl(), result);
    }

    @Override
    public CameraCountHealthResponseDto serviceHealth() {
        return cameraCountService.health();
    }

    private ClassroomResponseDto requireClassroom(Long classroomId, Permission permission) {
        ClassroomResponseDto classroom = classroomService.findByIdsIncludingDeactivated(List.of(classroomId))
                .stream()
                .findFirst()
                .orElseThrow(() -> ResourceNotFoundException.of("Classroom", classroomId));
        scopeResolver.requireAccess(permission, classroom.buildingId());
        return classroom;
    }

    private ClassroomResponseDto requireAvailableClassroom(Long classroomId) {
        ClassroomResponseDto classroom = requireClassroom(classroomId, Permission.CLASSROOM_CAMERA_MANAGE);
        if (classroom.unavailableReason() != null) {
            throw new ClassroomUnavailableForCameraException(classroomId);
        }
        return classroom;
    }

    private ClassroomCamera requireCamera(Long classroomId) {
        return cameraRepository.findById(classroomId)
                .orElseThrow(() -> ResourceNotFoundException.of(SUBJECT, classroomId));
    }

    private void requireNoCamera(Long classroomId) {
        if (cameraRepository.existsById(classroomId)) {
            throw new ClassroomCameraAlreadyExistsException(classroomId);
        }
    }

    // Fuera de toda transacción: puede tardar 50 s.
    private boolean probe(ClassroomCameraRequestDto dto) {
        cipher.requireAvailable();
        if (UNREADABLE.equals(RtspUrls.mask(dto.rtspUrl()))) {
            throw new InvalidCameraUrlException(
                    "La URL de la cámara no es válida: los caracteres especiales de la clave van codificados "
                            + "(@ como %40, # como %23)");
        }
        CameraProbeResponseDto result;
        try {
            result = cameraCountService.probe(dto.rtspUrl());
        } catch (CameraCountUnavailableException | CameraCountFailedException e) {
            if (dto.unverifiedAllowed()) {
                return false;
            }
            throw new CameraProbeUnavailableException((SigaAppException) e);
        }
        if (!result.connects()) {
            throw new CameraNotConnectingException(result.failure());
        }
        return true;
    }

    private static ClassroomCameraResponseDto toResponse(ClassroomCamera camera, ClassroomResponseDto classroom) {
        return new ClassroomCameraResponseDto(camera.getClassroomId(), classroom.roomNumber(),
                classroom.buildingId(), classroom.buildingName(), classroom.unavailableReason(),
                camera.getMaskedUrl(), camera.isConnectionVerified(), camera.getUrlUpdatedAt());
    }
}
