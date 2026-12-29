package ar.edu.utn.frc.siga.space.service;

import java.util.Set;
import ar.edu.utn.frc.siga.space.dto.response.DeactivationImpactDto;
import ar.edu.utn.frc.siga.space.service.command.ClassroomDeactivation;
import org.springframework.modulith.NamedInterface;

@NamedInterface("api")
public interface ClassroomDeactivationHandler {

    DeactivationImpactDto preview(ClassroomDeactivation deactivation);

    DeactivationImpactDto apply(ClassroomDeactivation deactivation);

    /** Future classes that lost one of these classrooms when it was deactivated and still have none. */
    default int countClassesWithoutRoom(Set<Long> classroomIds) {
        return 0;
    }
}
