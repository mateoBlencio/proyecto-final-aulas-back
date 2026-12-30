package ar.edu.utn.frc.siga.notification.api;

import org.springframework.modulith.NamedInterface;

import java.util.List;

/** {@code html} solo viene si el mensaje tiene formato; {@code quoted} es el correo original de un reenvío. */
@NamedInterface("api")
public record SentMailContent(String text, String html, String quoted, List<String> cc, List<SentAttachment> attachments) {

    @NamedInterface("api")
    public record SentAttachment(String name, long size) {
    }
}
