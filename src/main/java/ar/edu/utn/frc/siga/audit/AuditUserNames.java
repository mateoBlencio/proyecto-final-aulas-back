package ar.edu.utn.frc.siga.audit;

import org.springframework.modulith.NamedInterface;

import java.util.Collection;
import java.util.HashMap;
import java.util.Map;

/**
 * Resolves the users that appear in the log. The module that owns the users implements it as a
 * bean; {@code audit} never depends on the domain modules.
 */
@NamedInterface("api")
public interface AuditUserNames {

    /** User by email, resolved in one lookup. An email with no user is absent from the result. */
    Map<String, AuditUser> users(Collection<String> emails);

    /** Full name by email. An email with no user or no name is absent from the result. */
    default Map<String, String> fullNames(Collection<String> emails) {
        Map<String, String> names = new HashMap<>();
        users(emails).forEach((email, user) -> {
            if (user.fullName() != null) {
                names.put(email, user.fullName());
            }
        });
        return names;
    }
}
