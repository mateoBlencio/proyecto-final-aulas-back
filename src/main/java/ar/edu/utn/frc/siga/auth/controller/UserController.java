package ar.edu.utn.frc.siga.auth.controller;

import ar.edu.utn.frc.siga.auth.dto.request.VerifyEmailRequestDto;
import ar.edu.utn.frc.siga.auth.dto.request.AssignRoleRequestDto;
import ar.edu.utn.frc.siga.auth.dto.request.CreateUserRequestDto;
import ar.edu.utn.frc.siga.auth.dto.request.UpdateUserEnabledRequestDto;
import ar.edu.utn.frc.siga.auth.dto.response.RoleAssignmentDto;
import ar.edu.utn.frc.siga.auth.dto.response.UserResponseDto;
import ar.edu.utn.frc.siga.auth.model.SystemRole;
import ar.edu.utn.frc.siga.auth.model.UserPhoto;
import ar.edu.utn.frc.siga.auth.service.UserPhotoService;
import io.swagger.v3.oas.annotations.Operation;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.web.context.request.WebRequest;
import ar.edu.utn.frc.siga.auth.security.SecurityUser;
import ar.edu.utn.frc.siga.auth.service.RoleAssignmentService;
import ar.edu.utn.frc.siga.auth.service.UserService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@Slf4j
@RestController
@RequestMapping("${siga.api.base-path}/users")
@RequiredArgsConstructor
public class UserController {

    private final UserService userService;
    private final RoleAssignmentService roleAssignmentService;
    private final UserPhotoService userPhotoService;

    @PostMapping
    @PreAuthorize("hasAuthority('PERM_USER_MANAGE')")
    @Operation(summary = "Crear un usuario",
            description = "Lo crea sin contraseña conocida y le manda un correo con un enlace de un solo uso para "
                    + "elegirla. initialRoles da uno o varios roles en la misma transacción.")
    public ResponseEntity<UserResponseDto> create(@Valid @RequestBody CreateUserRequestDto dto,
                                                   @AuthenticationPrincipal SecurityUser principal) {
        log.debug("POST /v1/users: email={}", dto.email());
        UserResponseDto response = userService.create(dto, principal.getEmail());
        log.info("Usuario creado vía controller: id={}", response.id());
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    @PostMapping("/email-verification")
    @PreAuthorize("hasAuthority('PERM_USER_MANAGE')")
    @Operation(summary = "Verificar un correo antes del alta",
            description = "204 si se puede usar; 400 con errors.email si no es institucional o ya tiene usuario.")
    public ResponseEntity<Void> verifyEmail(@Valid @RequestBody VerifyEmailRequestDto dto) {
        userService.verifyEmail(dto.email());
        return ResponseEntity.noContent().build();
    }

    @PatchMapping("/{id}/enabled")
    @PreAuthorize("hasAuthority('PERM_USER_MANAGE')")
    public ResponseEntity<UserResponseDto> setEnabled(@PathVariable Long id,
                                                      @Valid @RequestBody UpdateUserEnabledRequestDto dto,
                                                      @AuthenticationPrincipal SecurityUser principal) {
        log.debug("PATCH /v1/users/{}/enabled: enabled={}", id, dto.enabled());
        UserResponseDto response = userService.setEnabled(id, dto.enabled(), principal.getEmail());
        log.info("Estado de usuario actualizado vía controller: id={}, enabled={}", response.id(), dto.enabled());
        return ResponseEntity.ok(response);
    }

    @DeleteMapping("/{id}/sessions")
    @PreAuthorize("hasAuthority('PERM_USER_MANAGE')")
    @Operation(summary = "Cerrar las sesiones de un usuario",
            description = "Revoca todas sus sesiones sin inhabilitarlo. Un token de acceso ya emitido sirve hasta "
                    + "vencer. 204 aunque no tenga sesiones abiertas; 404 si el usuario no existe; 400 si es "
                    + "el propio usuario, que cierra la suya con Cerrar sesión.")
    public ResponseEntity<Void> closeSessions(@PathVariable Long id,
                                              @AuthenticationPrincipal SecurityUser principal) {
        log.debug("DELETE /v1/users/{}/sessions", id);
        userService.closeSessions(id, principal.getEmail());
        return ResponseEntity.noContent().build();
    }

    @GetMapping
    @PreAuthorize("hasAuthority('PERM_USER_READ')")
    public ResponseEntity<Page<UserResponseDto>> findEnabled(
            @PageableDefault(size = 15, sort = "id", direction = Sort.Direction.ASC) Pageable pageable) {
        log.debug("GET /v1/users: page={}", pageable.getPageNumber());
        Page<UserResponseDto> page = userService.findEnabled(pageable);
        log.info("Usuarios habilitados listados: total={}", page.getTotalElements());
        return ResponseEntity.ok(page);
    }

    @GetMapping("/{id}/photo")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "Foto de perfil de un usuario",
            description = "JPEG con ETag y caché privada. 304 si If-None-Match coincide; 404 si no tiene foto.")
    public ResponseEntity<byte[]> photo(@PathVariable Long id, WebRequest request) {
        String etag = "\"" + userPhotoService.findUpdatedAt(id).toEpochMilli() + "\"";
        CacheControl cache = CacheControl.noCache().cachePrivate();
        if (request.checkNotModified(etag)) {
            return ResponseEntity.status(HttpStatus.NOT_MODIFIED).cacheControl(cache).eTag(etag).build();
        }
        UserPhoto photo = userPhotoService.find(id);
        return ResponseEntity.ok()
                .cacheControl(cache)
                .eTag(etag)
                .contentType(MediaType.parseMediaType(photo.getContentType()))
                .body(photo.getContent());
    }

    @GetMapping("/disabled")
    @PreAuthorize("hasAuthority('PERM_USER_MANAGE')")
    public ResponseEntity<Page<UserResponseDto>> findDisabled(
            @PageableDefault(size = 15, sort = "id", direction = Sort.Direction.ASC) Pageable pageable) {
        log.debug("GET /v1/users/disabled: page={}", pageable.getPageNumber());
        Page<UserResponseDto> page = userService.findDisabled(pageable);
        log.info("Usuarios inhabilitados listados: total={}", page.getTotalElements());
        return ResponseEntity.ok(page);
    }

    @GetMapping("/with-role")
    @PreAuthorize("hasAuthority('PERM_USER_READ')")
    public ResponseEntity<List<UserResponseDto>> findByRoleForBuilding(@RequestParam SystemRole role,
                                                                       @RequestParam Long buildingId) {
        log.debug("GET /v1/users/with-role: role={}, buildingId={}", role, buildingId);
        List<UserResponseDto> users = userService.findByRoleForBuilding(role, buildingId);
        log.info("Usuarios con rol {} sobre el edificio {}: total={}", role, buildingId, users.size());
        return ResponseEntity.ok(users);
    }

    @PostMapping("/{id}/role-assignments")
    @PreAuthorize("hasAuthority('PERM_ROLE_ASSIGN')")
    public ResponseEntity<RoleAssignmentDto> assignRole(@PathVariable Long id,
                                                         @Valid @RequestBody AssignRoleRequestDto dto,
                                                         @AuthenticationPrincipal SecurityUser principal) {
        log.debug("POST /v1/users/{}/role-assignments: role={}", id, dto.role());
        RoleAssignmentDto response = roleAssignmentService.assign(id, dto, principal.getEmail());
        log.info("Rol asignado vía controller: userId={}, assignmentId={}", id, response.id());
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    @DeleteMapping("/{id}/role-assignments/{assignmentId}")
    @PreAuthorize("hasAuthority('PERM_ROLE_ASSIGN')")
    public ResponseEntity<Void> revokeRole(@PathVariable Long id, @PathVariable Long assignmentId,
                                           @AuthenticationPrincipal SecurityUser principal) {
        log.debug("DELETE /v1/users/{}/role-assignments/{}", id, assignmentId);
        roleAssignmentService.revoke(id, assignmentId, principal.getEmail());
        log.info("Asignación revocada vía controller: userId={}, assignmentId={}", id, assignmentId);
        return ResponseEntity.noContent().build();
    }
}
