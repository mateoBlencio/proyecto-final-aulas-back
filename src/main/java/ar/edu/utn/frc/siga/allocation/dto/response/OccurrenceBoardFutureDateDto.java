package ar.edu.utn.frc.siga.allocation.dto.response;

import ar.edu.utn.frc.siga.allocation.model.FutureDateRoom;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.LocalDate;

public record OccurrenceBoardFutureDateDto(
        LocalDate date,
        @Schema(description = "UNALLOCATED si le falta al menos un aula; RELEASED si la clase no usa aula "
                + "(virtual, cancelada u otro motivo); ALLOCATED si tiene todas sus aulas.")
        FutureDateRoom room
) {
}
