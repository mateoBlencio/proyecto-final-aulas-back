package ar.edu.utn.frc.siga.audit;

import ar.edu.utn.frc.siga.common.dto.AvatarDto;
import org.springframework.modulith.NamedInterface;

/** Public data of a user that appears in a log. All but the id may be null. */
@NamedInterface("api")
public record AuditUser(Long id, String fullName, Long photoVersion, AvatarDto avatar) {
}
