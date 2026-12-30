package ar.edu.utn.frc.siga.mailbox.dto.response;

import java.time.Instant;

public record MailThreadSummaryDto(String id, String subject, Long itemId, String name, String email, String preview,
                                   Instant lastAt, int messageCount, boolean unread, boolean awaitsReply,
                                   boolean received, boolean starred, boolean withAttachments) {
}
