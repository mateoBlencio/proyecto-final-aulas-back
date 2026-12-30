package ar.edu.utn.frc.siga.mailbox.dto.response;

import java.time.Instant;
import java.util.List;

public record MailDraftDto(Long id, String threadId, String forwardedThreadId, String forwardedMessageId, String to,
                           List<String> cc, List<String> bcc, String subject, String body, Instant updatedAt) {
}
