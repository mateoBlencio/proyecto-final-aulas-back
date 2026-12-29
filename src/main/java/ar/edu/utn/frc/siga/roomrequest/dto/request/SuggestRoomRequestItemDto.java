package ar.edu.utn.frc.siga.roomrequest.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;

import java.util.List;

@Schema(description = "Aulas a excluir de la sugerencia del algoritmo")
public record SuggestRoomRequestItemDto(
        @Size(max = 200) List<Long> excludedClassroomIds,
        @Schema(description = "Cantidad de sugerencias, de 1 a 5. Por defecto, 1") @Min(1) @Max(5) Integer limit
) {
}
