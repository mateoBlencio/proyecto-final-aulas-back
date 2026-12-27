package ar.edu.utn.frc.siga.sysacad.api;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;

public record SysacadWriteStatusDto(
        String mode,
        Instant lastRunStartedAt,
        Instant lastRunFinishedAt,
        String lastResult,
        Instant lastViewReadAt,
        Instant outageSince,
        Instant pausedUntil,
        String lastError,
        long reviewCount,
        long waitingCount,
        @Schema(description = "Última vez que una corrida cambió algo en SysAcad. Null si nunca se envió.")
        Instant lastSentAt,
        @Schema(description = "Horarios que SysAcad confirmó en esa corrida; una corrida sin cambios no lo pisa. "
                + "Null si nunca se envió.")
        Integer lastSentCount,
        @Schema(description = "Última planilla que cargó al menos una fila. Null si nunca se importó.")
        LastImport lastImport
) {

    public record LastImport(Instant importedAt, @Schema(description = "Eventos de la planilla que quedaron cargados, "
            + "nuevos o ya existentes") int events) {
    }
}
