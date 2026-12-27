package ar.edu.utn.frc.siga.audit;

import org.springframework.modulith.NamedInterface;

import java.util.Collection;
import java.util.Map;

/**
 * Resolves the users that appear in the log. The module that owns the users implements it as a
 * bean; {@code audit} never depends on the domain modules.
 */
@NamedInterface("api")
public interface AuditUserNames {

    /** User by email, resolved in one lookup. An email with no user is absent from the result. */
    Map<String, AuditUser> users(Collection<String> emails);
}
