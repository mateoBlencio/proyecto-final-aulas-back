package ar.edu.utn.frc.siga.mailbox.dto.request;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.util.List;

public record NewMailRequestDto(
        String threadId,
        @Valid ForwardedMailDto forwarded,
        Long draftId,
        @NotBlank(message = "Ingrese el destinatario") @Email(message = "Ingrese un correo válido")
        @Size(max = 150, message = "Hasta 150 caracteres") String to,
        @Size(max = 20, message = "Hasta 20 direcciones en copia")
        List<@NotBlank @Email(message = "Ingrese un correo válido") @Size(max = 150) String> cc,
        @Size(max = 20, message = "Hasta 20 direcciones en copia oculta")
        List<@NotBlank @Email(message = "Ingrese un correo válido") @Size(max = 150) String> bcc,
        @NotBlank(message = "Ingrese el asunto") @Size(max = 200, message = "Hasta 200 caracteres") String subject,
        @NotBlank(message = "Escriba el mensaje") @Size(max = 60000, message = "El mensaje es demasiado largo")
        String body) {

    public NewMailRequestDto {
        cc = cc == null ? List.of() : cc;
        bcc = bcc == null ? List.of() : bcc;
    }
}
