package ar.edu.utn.frc.siga.unseenchanges.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;

public record UnseenChangesDto(
        @Schema(description = "Eventos con aula asignada, cambiada o liberada desde la última visita a Asignaciones. "
                + "Hasta 100. Null si el usuario no puede ver esa pantalla.")
        Integer allocations,
        @Schema(description = "Eventos creados, modificados o con cambio de aula desde la última visita a Eventos. "
                + "Hasta 100. Null si el usuario no puede ver esa pantalla.")
        Integer events
) {
}
