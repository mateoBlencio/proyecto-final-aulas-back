package ar.edu.utn.frc.siga.auth.service.impl;

import java.util.Set;
import java.util.HashSet;
import lombok.RequiredArgsConstructor;
import ar.edu.utn.frc.siga.auth.repository.UserRepository.UserProfile;
import ar.edu.utn.frc.siga.auth.repository.UserRepository;
import ar.edu.utn.frc.siga.audit.AuditLabelProvider;
import ar.edu.utn.frc.siga.audit.AuditedRecord;
import ar.edu.utn.frc.siga.auth.model.User;
import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Label of a user: first and last name from the audited state. Revisions older than those columns take the current name;
 * the email is the last resort. The summary, which is stored, keeps the email.
 */
@Component
@RequiredArgsConstructor
class UserAuditLabelProvider implements AuditLabelProvider {

    private final UserRepository userRepository;

    @Override
    public Class<?> entityType() {
        return User.class;
    }

    @Override
    public Map<String, String> labels(List<AuditedRecord> records) {
        Map<String, String> labels = summaryLabels(records);
        Set<Long> unnamed = new HashSet<>();
        for (AuditedRecord record : records) {
            String name = User.fullName(record.text("firstName"), record.text("lastName"));
            if (name != null) {
                labels.put(record.recordId(), name);
            } else {
                unnamed.add(Long.valueOf(record.recordId()));
            }
        }
        if (!unnamed.isEmpty()) {
            for (UserProfile user : userRepository.findProfilesByIdIn(unnamed)) {
                if (user.fullName() != null) {
                    labels.put(user.getId().toString(), user.fullName());
                }
            }
        }
        return labels;
    }

    @Override
    public Map<String, String> summaryLabels(List<AuditedRecord> records) {
        Map<String, String> labels = new HashMap<>();
        for (AuditedRecord record : records) {
            String email = record.text("email");
            if (email != null) {
                labels.put(record.recordId(), email);
            }
        }
        return labels;
    }
}
