package ar.edu.utn.frc.siga.roomrequest.dto.response;

import ar.edu.utn.frc.siga.space.dto.response.ClassroomResponseDto;
import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

@Schema(description = "Aulas sugeridas por el algoritmo para un pedido; NO_ROOM_AVAILABLE si ninguna cumple las reglas hard")
public record RoomRequestSuggestionResponseDto(
        String suggestionId,
        Long itemId,
        SuggestionStatus status,
        List<ClassroomResponseDto> classrooms,
        int overcrowdedBy,
        @Schema(description = "Todas las sugerencias, de mejor a peor; los campos de arriba repiten la primera")
        List<Option> suggestions
) {
    @Schema(name = "RoomRequestSuggestionOptionDto")
    public record Option(String suggestionId, SuggestionStatus status, List<ClassroomResponseDto> classrooms,
                         int overcrowdedBy) {
    }

    public static RoomRequestSuggestionResponseDto of(Long itemId, List<Option> suggestions) {
        if (suggestions.isEmpty()) {
            return new RoomRequestSuggestionResponseDto(null, itemId, SuggestionStatus.NO_ROOM_AVAILABLE, List.of(), 0,
                    List.of());
        }
        Option best = suggestions.getFirst();
        return new RoomRequestSuggestionResponseDto(best.suggestionId(), itemId, best.status(), best.classrooms(),
                best.overcrowdedBy(), suggestions);
    }

    public enum SuggestionStatus { SUGGESTED, PARTIAL, NO_ROOM_AVAILABLE }
}
