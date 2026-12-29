package ar.edu.utn.frc.siga.occupancy.controller;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import jakarta.servlet.http.HttpServletRequest;
import ar.edu.utn.frc.siga.occupancy.dto.request.ClassroomCameraRemovalRequestDto;
import ar.edu.utn.frc.siga.auth.security.SecurityUser;
import ar.edu.utn.frc.siga.auth.service.AccountService;
import ar.edu.utn.frc.siga.cameracount.dto.response.CameraCountHealthResponseDto;
import ar.edu.utn.frc.siga.occupancy.dto.request.ClassroomCameraRequestDto;
import ar.edu.utn.frc.siga.occupancy.dto.response.ClassroomCameraCountResponseDto;
import ar.edu.utn.frc.siga.occupancy.dto.response.ClassroomCameraResponseDto;
import ar.edu.utn.frc.siga.occupancy.service.ClassroomCameraService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("${siga.api.base-path}")
@RequiredArgsConstructor
@Tag(name = "Cámara del aula", description = "Cámara IP de cada aula (0 o 1); la URL se guarda cifrada")
public class ClassroomCameraController {

    private static final String CAMERA_PATH = "/classrooms/{classroomId}/camera";

    private final ClassroomCameraService cameraService;
    private final AccountService accountService;

    @GetMapping("/classroom-cameras")
    @PreAuthorize("hasAuthority('PERM_CLASSROOM_CAMERA_READ')")
    @Operation(summary = "Listar aulas con cámara",
               description = "Solo las de los edificios al alcance del usuario, ordenadas por edificio y número.")
    public ResponseEntity<List<ClassroomCameraResponseDto>> findAll() {
        return ResponseEntity.ok(cameraService.findAll());
    }

    @GetMapping(CAMERA_PATH)
    @PreAuthorize("hasAuthority('PERM_CLASSROOM_CAMERA_READ')")
    @Operation(summary = "Obtener la cámara de un aula",
               description = "La URL se devuelve enmascarada. 404 si el aula no existe o no tiene cámara, 403 si es "
                       + "de un edificio fuera del alcance.")
    public ResponseEntity<ClassroomCameraResponseDto> findByClassroomId(@PathVariable Long classroomId) {
        return ResponseEntity.ok(cameraService.findByClassroomId(classroomId));
    }

    @PostMapping(CAMERA_PATH)
    @PreAuthorize("hasAuthority('PERM_CLASSROOM_CAMERA_MANAGE')")
    @Operation(summary = "Agregar la cámara de un aula",
               description = "Exige la contraseña de quien la carga (400 si no es correcta, 429 tras varios "
                       + "intentos). Prueba la conexión antes de guardar (puede tardar 50 s). 409 si el aula ya tiene cámara "
                       + "o no está disponible; 422 si la cámara no conecta o la URL es rechazada; 503 si el servicio "
                       + "de conteo no puede probarla (se puede repetir con allowUnverified=true).")
    public ResponseEntity<ClassroomCameraResponseDto> add(@PathVariable Long classroomId,
                                                          @Valid @RequestBody ClassroomCameraRequestDto dto,
                                                          @AuthenticationPrincipal SecurityUser principal,
                                                          HttpServletRequest request) {
        accountService.confirmPassword(principal, dto.currentPassword(), request.getRemoteAddr());
        return ResponseEntity.status(HttpStatus.CREATED).body(cameraService.add(classroomId, dto));
    }

    @PutMapping(CAMERA_PATH)
    @PreAuthorize("hasAuthority('PERM_CLASSROOM_CAMERA_MANAGE')")
    @Operation(summary = "Editar la cámara de un aula",
               description = "Reemplaza la URL, con la misma contraseña y prueba de conexión que el alta. 404 "
                       + "sin cámara.")
    public ResponseEntity<ClassroomCameraResponseDto> replace(@PathVariable Long classroomId,
                                                              @Valid @RequestBody ClassroomCameraRequestDto dto,
                                                              @AuthenticationPrincipal SecurityUser principal,
                                                              HttpServletRequest request) {
        accountService.confirmPassword(principal, dto.currentPassword(), request.getRemoteAddr());
        return ResponseEntity.ok(cameraService.replace(classroomId, dto));
    }

    @DeleteMapping(CAMERA_PATH)
    @PreAuthorize("hasAuthority('PERM_CLASSROOM_CAMERA_MANAGE')")
    @Operation(summary = "Eliminar la cámara de un aula",
               description = "Borrado definitivo, con la contraseña de quien lo pide. Funciona también con el aula dada de baja. 404 sin cámara.")
    public ResponseEntity<Void> delete(@PathVariable Long classroomId,
                                       @Valid @RequestBody ClassroomCameraRemovalRequestDto dto,
                                       @AuthenticationPrincipal SecurityUser principal,
                                       HttpServletRequest request) {
        accountService.confirmPassword(principal, dto.currentPassword(), request.getRemoteAddr());
        cameraService.delete(classroomId);
        return ResponseEntity.noContent().build();
    }

    @PostMapping(CAMERA_PATH + "/count")
    @PreAuthorize("hasAuthority('PERM_CLASSROOM_CAMERA_MANAGE')")
    @Operation(summary = "Contar personas con la cámara del aula",
               description = "Cuenta personas con la cámara guardada del aula y no guarda el resultado. Tarda unos "
                       + "25 s y hasta 90 s. 404 si el aula no existe o no tiene cámara, 403 fuera del alcance, 409 "
                       + "si la URL guardada no se puede descifrar, 422 si el servicio rechaza la URL, 503 si el "
                       + "servicio está ocupado, caído o deshabilitado (con Retry-After si lo informa), 502 ante "
                       + "otro error del servicio.")
    public ResponseEntity<ClassroomCameraCountResponseDto> count(@PathVariable Long classroomId) {
        return ResponseEntity.ok(cameraService.count(classroomId));
    }

    @GetMapping("/classroom-cameras/service-health")
    @PreAuthorize("hasAuthority('PERM_CLASSROOM_CAMERA_MANAGE')")
    @Operation(summary = "Estado del servicio de conteo",
               description = "ready=false mientras el servicio carga el modelo (hasta 2 minutos después de un "
                       + "reinicio). Responde 503 si el servicio no responde o está deshabilitado en el entorno.")
    public ResponseEntity<CameraCountHealthResponseDto> serviceHealth() {
        return ResponseEntity.ok(cameraService.serviceHealth());
    }
}
