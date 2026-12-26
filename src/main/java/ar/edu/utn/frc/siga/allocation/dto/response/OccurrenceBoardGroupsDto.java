package ar.edu.utn.frc.siga.allocation.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalDate;
import java.util.List;

@Schema(description = "Cantidad de eventos del tablero por fecha de la próxima clase, o de la próxima sin aula")
public record OccurrenceBoardGroupsDto(int total, List<Group> groups) {

    public enum Key { THIS_WEEK, NEXT_WEEK, LATER, NO_UPCOMING }

    @Schema(name = "OccurrenceBoardGroupDto")
    public record Group(Key key, LocalDate from, LocalDate to, int count) {
    }
}
