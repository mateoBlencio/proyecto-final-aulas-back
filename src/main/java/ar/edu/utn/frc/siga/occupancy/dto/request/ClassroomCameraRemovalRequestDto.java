package ar.edu.utn.frc.siga.occupancy.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record ClassroomCameraRemovalRequestDto(
        @Schema(description = "Contraseña de quien hace el cambio.")
        @NotBlank
        @Size(max = 72)
        String currentPassword
) {

    @Override
    public String toString() {
        return "ClassroomCameraRemovalRequestDto[]";
    }
}
