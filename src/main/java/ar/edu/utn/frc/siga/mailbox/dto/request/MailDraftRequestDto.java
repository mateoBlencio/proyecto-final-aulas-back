package ar.edu.utn.frc.siga.mailbox.dto.request;

import jakarta.validation.constraints.Size;

import java.util.List;

public record MailDraftRequestDto(
        @Size(max = 60) String threadId,
        @Size(max = 60) String forwardedThreadId,
        @Size(max = 300) String forwardedMessageId,
        @Size(max = 150) String to,
        @Size(max = 20) List<@Size(max = 150) String> cc,
        @Size(max = 20) List<@Size(max = 150) String> bcc,
        @Size(max = 200) String subject,
        @Size(max = 60000) String body) {
}
