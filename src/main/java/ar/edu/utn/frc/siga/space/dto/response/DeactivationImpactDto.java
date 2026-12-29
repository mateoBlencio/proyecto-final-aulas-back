package ar.edu.utn.frc.siga.space.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;
import org.springframework.modulith.NamedInterface;

import java.util.ArrayList;
import java.util.List;

@NamedInterface("api")
public record DeactivationImpactDto(
        @Schema(description = "Aulas que dejan de ofrecerse; no cuenta las que ya estaban desactivadas")
        int classrooms,
        int releasedClasses,
        int mergedClasses,
        int affectedRoomRequests,
        List<AffectedRoomRequestDto> visibleRoomRequests
) {

    public static final DeactivationImpactDto EMPTY = new DeactivationImpactDto(0, 0, 0, List.of());

    public DeactivationImpactDto(int releasedClasses, int mergedClasses, int affectedRoomRequests,
            List<AffectedRoomRequestDto> visibleRoomRequests) {
        this(0, releasedClasses, mergedClasses, affectedRoomRequests, visibleRoomRequests);
    }

    public DeactivationImpactDto withClassrooms(int classrooms) {
        return new DeactivationImpactDto(classrooms, releasedClasses, mergedClasses, affectedRoomRequests,
                visibleRoomRequests);
    }

    public DeactivationImpactDto plus(DeactivationImpactDto other) {
        List<AffectedRoomRequestDto> visible = new ArrayList<>(visibleRoomRequests);
        visible.addAll(other.visibleRoomRequests);
        return new DeactivationImpactDto(classrooms + other.classrooms, releasedClasses + other.releasedClasses,
                mergedClasses + other.mergedClasses, affectedRoomRequests + other.affectedRoomRequests, visible);
    }
}
