package ar.edu.utn.frc.siga.space.dto.request;

import ar.edu.utn.frc.siga.space.model.PermissionMode;
import java.util.List;
import jakarta.validation.constraints.Size;
import jakarta.validation.Valid;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

public record ClassroomRequestDto(
    @NotNull Integer roomNumber,
    @NotNull @Positive Integer capacity,
    @NotNull Long classroomTypeId,
    @NotNull Long buildingId,
    @Schema(description = ONLY_ON_CREATE) @Size(max = 500) String observations,
    @Schema(description = ONLY_ON_CREATE) @Valid List<ClassroomResourceRequestDto> resources,
    @Schema(description = ONLY_ON_CREATE + " Sin valor: cualquier materia puede usar el aula.")
    PermissionMode permissionMode,
    @Schema(description = ONLY_ON_CREATE) @Valid List<ClassroomPermissionTargetRequestDto> permissionTargets
) {

    private static final String ONLY_ON_CREATE = "Solo en el alta; después se edita en /classrooms/{id}/details.";

    public ClassroomRequestDto(Integer roomNumber, Integer capacity, Long classroomTypeId, Long buildingId) {
        this(roomNumber, capacity, classroomTypeId, buildingId, null, null, null, null);
    }
}
