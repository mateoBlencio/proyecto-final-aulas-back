package ar.edu.utn.frc.siga.mailbox.dto.request;

import jakarta.validation.constraints.NotBlank;

public record ForwardedMailDto(@NotBlank String threadId, @NotBlank String messageId, boolean withAttachments) {
}
