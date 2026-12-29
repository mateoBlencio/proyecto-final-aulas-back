package ar.edu.utn.frc.siga.allocation.dto.response;

import ar.edu.utn.frc.siga.events.dto.response.AcademicEventResponseDto;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.LocalDate;
import java.util.List;

public record OccurrenceBoardEventDto(
        AcademicEventResponseDto event,
        OccurrenceBoardSummaryDto summary,
        List<OccurrenceBoardDateDto> occurrences,
        @Schema(description = "Primera fecha futura del rango a la que le falta aula, sin aplicar 'issues'. "
                + "Null si no le falta en ninguna.")
        LocalDate nextUnallocatedDate,
        @Schema(description = "Todas las fechas futuras visibles del rango, ascendentes, sin aplicar 'issues'.")
        List<OccurrenceBoardFutureDateDto> futureDates,
        @Schema(description = "Primera fecha futura visible del rango, sin aplicar 'issues'. Null si no queda ninguna.")
        LocalDate nextDate,
        @Schema(description = "Operaciones hechas por personas que pasaron el evento de un aula a otra. No cuenta la "
                + "primera asignación, quitar el aula, la importación ni SysAcad.")
        int roomChangeCount
) {
}
