package ar.edu.utn.frc.siga.mailbox.dto.request;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record NewMailRequestDto(
        @NotBlank(message = "Ingrese el destinatario") @Email(message = "Ingrese un correo válido")
        @Size(max = 150, message = "Hasta 150 caracteres") String to,
        @NotBlank(message = "Ingrese el asunto") @Size(max = 200, message = "Hasta 200 caracteres") String subject,
        @NotBlank(message = "Escriba el mensaje") @Size(max = 10000, message = "Hasta 10000 caracteres") String body) {
}
