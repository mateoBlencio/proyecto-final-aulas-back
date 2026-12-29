package ar.edu.utn.frc.siga.space.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;

public record ActivationImpactDto(
        @Schema(description = "Aulas que vuelven a ofrecerse")
        int classrooms,
        @Schema(description = "Aulas que siguen sin ofrecerse porque ellas o su edificio siguen desactivados")
        int stillDeactivated,
        @Schema(description = "Clases futuras que perdieron su aula con la baja y siguen sin una; no la recuperan")
        int classesWithoutRoom
) {

    public static final ActivationImpactDto NOTHING = new ActivationImpactDto(0, 0, 0);
}
