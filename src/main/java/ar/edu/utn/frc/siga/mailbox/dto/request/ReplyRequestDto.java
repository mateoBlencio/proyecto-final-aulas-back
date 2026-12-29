package ar.edu.utn.frc.siga.mailbox.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record ReplyRequestDto(
        @NotBlank(message = "Escriba el mensaje") @Size(max = 10000, message = "Hasta 10000 caracteres") String body) {
}
