package ar.edu.utn.frc.siga.auth.service.impl;

import ar.edu.utn.frc.siga.audit.AuditUser;
import ar.edu.utn.frc.siga.audit.AuditUserNames;
import ar.edu.utn.frc.siga.auth.config.AuthDomainProperties;
import ar.edu.utn.frc.siga.auth.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@Component
@RequiredArgsConstructor
class UserAuditNames implements AuditUserNames {

    private final UserRepository userRepository;

    @Override
    @Transactional(readOnly = true)
    public Map<String, AuditUser> users(Collection<String> emails) {
        Set<String> normalized = emails.stream().map(AuthDomainProperties::normalizeEmail).collect(Collectors.toSet());
        Map<String, AuditUser> usersByNormalized = new HashMap<>();
        for (UserRepository.UserProfile user : userRepository.findProfilesByEmailIn(normalized)) {
            String fullName = Stream.of(user.getFirstName(), user.getLastName())
                    .filter(part -> part != null && !part.isBlank())
                    .reduce((first, last) -> first + " " + last)
                    .orElse(null);
            usersByNormalized.put(AuthDomainProperties.normalizeEmail(user.getEmail()), new AuditUser(user.getId(),
                    fullName, user.getPhotoUpdatedAt() == null ? null : user.getPhotoUpdatedAt().toEpochMilli()));
        }
        // Quien consulta busca con el correo tal como lo guardó la revisión.
        Map<String, AuditUser> users = new HashMap<>();
        for (String email : emails) {
            AuditUser user = usersByNormalized.get(AuthDomainProperties.normalizeEmail(email));
            if (user != null) {
                users.put(email, user);
            }
        }
        return users;
    }
}
