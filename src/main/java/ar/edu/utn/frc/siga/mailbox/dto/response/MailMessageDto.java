package ar.edu.utn.frc.siga.mailbox.dto.response;

import ar.edu.utn.frc.siga.notification.api.SentMailStatus;

import java.time.Instant;
import java.util.List;

public record MailMessageDto(String id, boolean outgoing, Instant sentAt, List<String> cc, String body, String quoted,
                             String html, String quotedHtml, boolean remoteImages,
                             List<MailAttachmentDto> attachments, SentMailStatus delivery, String authorEmail) {
}
