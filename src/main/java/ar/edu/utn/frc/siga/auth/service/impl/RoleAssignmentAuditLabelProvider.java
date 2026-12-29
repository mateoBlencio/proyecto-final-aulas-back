package ar.edu.utn.frc.siga.auth.service.impl;

import java.util.function.Function;
import ar.edu.utn.frc.siga.audit.AuditLabelProvider;
import ar.edu.utn.frc.siga.audit.AuditLabels;
import ar.edu.utn.frc.siga.audit.AuditedRecord;
import ar.edu.utn.frc.siga.auth.model.RoleAssignment;
import ar.edu.utn.frc.siga.auth.model.SystemRole;
import ar.edu.utn.frc.siga.auth.repository.UserRepository;
import ar.edu.utn.frc.siga.auth.repository.UserRepository.UserProfile;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Label of a role assignment: "Administrador de Ana Gómez", or the email if the user has no name. Without the user, only
 * the role. The summary, which is stored, keeps the email.
 */
@Component
@RequiredArgsConstructor
class RoleAssignmentAuditLabelProvider implements AuditLabelProvider {

    private final UserRepository userRepository;

    @Override
    public Class<?> entityType() {
        return RoleAssignment.class;
    }

    @Override
    public Map<String, String> labels(List<AuditedRecord> records) {
        return build(records, user -> user.fullName() == null ? user.getEmail() : user.fullName());
    }

    @Override
    public Map<String, String> summaryLabels(List<AuditedRecord> records) {
        return build(records, UserProfile::getEmail);
    }

    private Map<String, String> build(List<AuditedRecord> records, Function<UserProfile, String> nameOf) {
        Set<Long> userIds = records.stream().map(record -> record.longValue("user"))
                .filter(Objects::nonNull).collect(Collectors.toSet());
        Map<Long, String> names = userIds.isEmpty() ? new HashMap<>()
                : userRepository.findProfilesByIdIn(userIds).stream()
                        .collect(Collectors.toMap(UserProfile::getId, nameOf));

        Map<String, String> labels = new HashMap<>();
        for (AuditedRecord record : records) {
            String role = roleName(record.text("role"));
            if (role == null) {
                continue;
            }
            String name = names.get(record.longValue("user"));
            labels.put(record.recordId(), name == null ? role : role + " de " + name);
        }
        return labels;
    }

    private static String roleName(String role) {
        if (role == null) {
            return null;
        }
        try {
            return AuditLabels.constant(SystemRole.valueOf(role));
        } catch (IllegalArgumentException e) {
            return role;
        }
    }
}
