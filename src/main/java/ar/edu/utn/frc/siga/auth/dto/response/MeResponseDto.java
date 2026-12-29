package ar.edu.utn.frc.siga.auth.dto.response;

import ar.edu.utn.frc.siga.auth.model.TourSection;
import ar.edu.utn.frc.siga.common.dto.AvatarDto;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

public record MeResponseDto(
        Long id,
        String email,
        String firstName,
        String lastName,
        List<RoleAssignmentDto> roleAssignments,
        List<PermissionGrantDto> permissions,
        @Schema(description = "Versión de la foto de perfil. Nulo si no tiene foto.")
        Long photoVersion,
        AvatarDto avatar,
        @Schema(description = "Recorridos que el usuario todavía no terminó ni omitió.")
        List<TourSection> pendingTours) {
}
