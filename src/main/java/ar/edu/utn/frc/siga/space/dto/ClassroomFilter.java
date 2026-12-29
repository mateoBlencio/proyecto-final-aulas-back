package ar.edu.utn.frc.siga.space.dto;

import java.util.Set;

public record ClassroomFilter(
    Integer roomNumber,
    Long buildingId,
    Long classroomTypeId,
    Integer capacityMin,
    Integer capacityMax,
    boolean notInSysacad,
    Set<Long> resourceTypeIds,
    String q
) {
    public ClassroomFilter {
        resourceTypeIds = resourceTypeIds == null ? Set.of() : Set.copyOf(resourceTypeIds);
    }

    public ClassroomFilter(Integer roomNumber, Long buildingId, Long classroomTypeId, Integer capacityMin,
            Integer capacityMax, boolean notInSysacad) {
        this(roomNumber, buildingId, classroomTypeId, capacityMin, capacityMax, notInSysacad, Set.of(), null);
    }
}
