package ar.edu.utn.frc.siga.mailbox.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record CannedReplyRequestDto(
        @NotBlank(message = "Ingrese un nombre") @Size(max = 80, message = "Hasta 80 caracteres") String name,
        @NotBlank(message = "Escriba el mensaje") @Size(max = 60000, message = "El mensaje es demasiado largo")
        String body) {
}
