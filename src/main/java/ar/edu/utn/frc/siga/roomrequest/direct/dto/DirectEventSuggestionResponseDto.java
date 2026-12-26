package ar.edu.utn.frc.siga.roomrequest.direct.dto;

import ar.edu.utn.frc.siga.roomrequest.dto.response.AllowedClassroomDto;
import ar.edu.utn.frc.siga.roomrequest.dto.response.RoomRequestSuggestionResponseDto.SuggestionStatus;
import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

@Schema(description = "Aulas sugeridas por el algoritmo para un borrador de evento; NO_ROOM_AVAILABLE si ninguna cumple las reglas hard")
public record DirectEventSuggestionResponseDto(
        String suggestionId,
        SuggestionStatus status,
        List<AllowedClassroomDto> classrooms,
        int overcrowdedBy,
        @Schema(description = "Todas las sugerencias, de mejor a peor; los campos de arriba repiten la primera")
        List<Option> suggestions
) {
    @Schema(name = "DirectEventSuggestionOptionDto")
    public record Option(String suggestionId, SuggestionStatus status, List<AllowedClassroomDto> classrooms,
                         int overcrowdedBy) {
    }

    public static DirectEventSuggestionResponseDto of(List<Option> suggestions) {
        if (suggestions.isEmpty()) {
            return new DirectEventSuggestionResponseDto(null, SuggestionStatus.NO_ROOM_AVAILABLE, List.of(), 0, List.of());
        }
        Option best = suggestions.getFirst();
        return new DirectEventSuggestionResponseDto(best.suggestionId(), best.status(), best.classrooms(),
                best.overcrowdedBy(), suggestions);
    }
}
