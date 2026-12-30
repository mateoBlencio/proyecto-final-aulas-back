package ar.edu.utn.frc.siga.notification.api;

import org.springframework.modulith.NamedInterface;

import java.time.Instant;

@NamedInterface("api")
public record SentMail(Long id, NotificationTemplate template, String recipientName, String recipient, String subject,
                       Instant at, SentMailStatus status, String requestedBy, boolean attachments) {
}
