package ar.edu.utn.frc.siga.unseenchanges.dto.request;

import ar.edu.utn.frc.siga.unseenchanges.model.UnseenSection;
import jakarta.validation.constraints.NotNull;

public record MarkSectionSeenRequestDto(@NotNull UnseenSection section) {
}
