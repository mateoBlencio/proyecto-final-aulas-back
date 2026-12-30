package ar.edu.utn.frc.siga.mailbox.dto.request;

import ar.edu.utn.frc.siga.mailbox.dto.MailThreadAction;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;

public record MailThreadActionRequestDto(
        @NotEmpty(message = "Elija al menos una conversación")
        @Size(max = 100, message = "Hasta 100 conversaciones por vez") List<@NotBlank String> ids,
        @NotNull(message = "Elija qué hacer") MailThreadAction action) {
}
