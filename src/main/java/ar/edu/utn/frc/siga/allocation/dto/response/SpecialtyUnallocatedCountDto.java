package ar.edu.utn.frc.siga.allocation.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;

public record SpecialtyUnallocatedCountDto(
        @Schema(description = "Nombre de la especialidad. Null agrupa los eventos sin materia.")
        String specialty,
        long events
) {
}
