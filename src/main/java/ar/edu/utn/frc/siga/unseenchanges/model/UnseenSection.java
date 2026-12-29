package ar.edu.utn.frc.siga.unseenchanges.model;

import ar.edu.utn.frc.siga.common.security.Permission;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

@Getter
@RequiredArgsConstructor
public enum UnseenSection {
    ALLOCATIONS(Permission.ALLOCATION_READ),
    EVENTS(Permission.CONFLICT_READ);

    private final Permission readPermission;
}
