package ar.edu.utn.frc.siga.notification.api;

import org.springframework.modulith.NamedInterface;

@NamedInterface("api")
public record NotificationAttachment(String name, String contentType, byte[] content) {
}
