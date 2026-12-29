package ar.edu.utn.frc.siga.auth.controller;

import ar.edu.utn.frc.siga.auth.dto.request.ChooseAvatarRequest;
import ar.edu.utn.frc.siga.auth.dto.request.ChangePasswordRequest;
import ar.edu.utn.frc.siga.auth.dto.request.UpdateProfileRequest;
import ar.edu.utn.frc.siga.auth.dto.response.MeResponseDto;
import ar.edu.utn.frc.siga.auth.dto.response.TokenResponse;
import ar.edu.utn.frc.siga.auth.exception.ProfilePhotoException;
import ar.edu.utn.frc.siga.auth.model.TourSection;
import ar.edu.utn.frc.siga.auth.security.SecurityUser;
import ar.edu.utn.frc.siga.auth.service.AccountService;
import ar.edu.utn.frc.siga.auth.service.UserPhotoService;
import java.io.IOException;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.multipart.MultipartFile;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("${siga.api.base-path}/users/me")
@PreAuthorize("isAuthenticated()")
@RequiredArgsConstructor
@Tag(name = "Cuenta propia", description = "Datos, perfil y contraseña del usuario autenticado")
public class AccountController {

    private final AccountService accountService;
    private final UserPhotoService userPhotoService;

    @GetMapping
    @Operation(summary = "Mi cuenta", description = "Asignaciones de rol y permisos efectivos con su alcance por edificio.")
    public ResponseEntity<MeResponseDto> me(@AuthenticationPrincipal SecurityUser principal) {
        return ResponseEntity.ok(accountService.me(principal));
    }

    @PatchMapping
    @Operation(summary = "Editar mi nombre y apellido")
    public ResponseEntity<MeResponseDto> updateProfile(@Valid @RequestBody UpdateProfileRequest request,
                                                       @AuthenticationPrincipal SecurityUser principal) {
        return ResponseEntity.ok(accountService.updateProfile(principal, request));
    }

    @PutMapping(path = "/photo", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @Operation(summary = "Subir mi foto de perfil",
            description = "JPEG o PNG de hasta 2 MB en la parte 'file'. Se guarda como JPEG cuadrado de 256 px. "
                    + "Reemplaza al avatar elegido.")
    public ResponseEntity<MeResponseDto> replacePhoto(
            @RequestPart(name = "file", required = false) MultipartFile file,
            @AuthenticationPrincipal SecurityUser principal) throws IOException {
        if (file == null) {
            throw ProfilePhotoException.missingFile();
        }
        if (file.getSize() > UserPhotoService.MAX_BYTES) {
            throw ProfilePhotoException.tooLarge();
        }
        userPhotoService.replace(principal.getEmail(), file.getBytes());
        return ResponseEntity.ok(accountService.me(principal));
    }

    @PutMapping("/avatar")
    @Operation(summary = "Elegir mi avatar",
            description = "Guarda el estilo y la semilla con los que el cliente dibuja el avatar. Reemplaza a la foto subida.")
    public ResponseEntity<MeResponseDto> chooseAvatar(@Valid @RequestBody ChooseAvatarRequest request,
                                                      @AuthenticationPrincipal SecurityUser principal) {
        userPhotoService.chooseAvatar(principal.getEmail(), request.style(), request.seed());
        return ResponseEntity.ok(accountService.me(principal));
    }

    @PutMapping("/tours/{section}")
    @Operation(summary = "Dar por visto el recorrido de una pantalla",
            description = "MENU es el del menú lateral. Idempotente: conserva la primera fecha.")
    public ResponseEntity<Void> markTourSeen(@PathVariable TourSection section,
                                             @AuthenticationPrincipal SecurityUser principal) {
        accountService.markTourSeen(principal, section);
        return ResponseEntity.noContent().build();
    }

    @DeleteMapping("/tours")
    @Operation(summary = "Volver a empezar los recorridos", description = "Todos quedan pendientes otra vez.")
    public ResponseEntity<Void> restartTours(@AuthenticationPrincipal SecurityUser principal) {
        accountService.restartTours(principal);
        return ResponseEntity.noContent().build();
    }

    @DeleteMapping("/photo")
    @Operation(summary = "Quitar mi foto de perfil o mi avatar", description = "Vuelve a las iniciales. 204 también si no había nada.")
    public ResponseEntity<Void> removePhoto(@AuthenticationPrincipal SecurityUser principal) {
        userPhotoService.remove(principal.getEmail());
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/password")
    @Operation(summary = "Cambiar mi contraseña",
            description = "Exige la contraseña actual, revoca los refresh tokens y devuelve una sesión nueva.")
    public ResponseEntity<TokenResponse> changePassword(@Valid @RequestBody ChangePasswordRequest request,
                                                        @AuthenticationPrincipal SecurityUser principal,
                                                        HttpServletRequest httpRequest) {
        return ResponseEntity.ok(accountService.changePassword(principal, request, httpRequest.getRemoteAddr()));
    }
}
