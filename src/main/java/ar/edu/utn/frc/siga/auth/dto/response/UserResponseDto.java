package ar.edu.utn.frc.siga.auth.dto.response;

import ar.edu.utn.frc.siga.common.dto.AvatarDto;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.List;
import org.springframework.modulith.NamedInterface;

@NamedInterface("api")
public record UserResponseDto(
        Long id,
        String email,
        String firstName,
        String lastName,
        List<RoleAssignmentDto> roleAssignments,
        @Schema(description = "Versión de la foto de perfil. Nulo si no tiene foto.")
        Long photoVersion,
        @Schema(description = "Último ingreso con credenciales (no cuenta los refresh). Nulo si nunca ingresó.")
        Instant lastLoginAt,
        AvatarDto avatar) {
}
