package ar.edu.utn.frc.siga.notification.internal.repository;

import ar.edu.utn.frc.siga.notification.internal.model.NotificationStatus;

import java.time.Instant;

public interface SentMailRow {

    Long getId();

    String getTemplate();

    String getRecipientName();

    String getRecipient();

    String getSubject();

    Instant getCreatedAt();

    Instant getSentAt();

    NotificationStatus getStatus();

    String getRequestedBy();
}
