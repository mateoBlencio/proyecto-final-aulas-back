package ar.edu.utn.frc.siga.audit;

import org.springframework.modulith.NamedInterface;

/** Public data of a user that appears in a log. {@code fullName} and {@code photoVersion} may be null. */
@NamedInterface("api")
public record AuditUser(Long id, String fullName, Long photoVersion) {
}
