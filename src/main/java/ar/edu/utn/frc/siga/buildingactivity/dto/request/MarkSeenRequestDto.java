package ar.edu.utn.frc.siga.buildingactivity.dto.request;

import ar.edu.utn.frc.siga.buildingactivity.model.BuildingActivityTab;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;

public record MarkSeenRequestDto(
        @Size(min = 1, max = 200) List<@NotNull Long> ids,
        BuildingActivityTab tab
) {

    @AssertTrue(message = "Debe indicar ids o tab, pero no ambos ni ninguno")
    @Schema(hidden = true)
    public boolean isIdsOrTab() {
        return (ids == null) != (tab == null);
    }
}
