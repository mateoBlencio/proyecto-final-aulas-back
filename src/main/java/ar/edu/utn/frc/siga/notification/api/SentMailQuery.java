package ar.edu.utn.frc.siga.notification.api;

import org.springframework.modulith.NamedInterface;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

@NamedInterface("api")
public interface SentMailQuery {

    List<SentMail> findSince(Set<NotificationTemplate> templates, Instant since);

    Map<Long, SentMailContent> contents(Collection<Long> ids);

    Optional<NotificationAttachment> attachment(Long id, int index);
}
