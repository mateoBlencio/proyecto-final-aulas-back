package ar.edu.utn.frc.siga.notification.internal.render;

import ar.edu.utn.frc.siga.notification.api.NotificationAttachment;

import java.util.List;

public record RenderedNotification(String subject, String body, List<String> replyTo, List<String> cc,
                                   List<String> bcc, String inReplyTo,
                                   List<NotificationAttachment> attachments) {

    public RenderedNotification(String subject, String body, List<String> replyTo, List<String> cc, List<String> bcc,
                                String inReplyTo) {
        this(subject, body, replyTo, cc, bcc, inReplyTo, List.of());
    }

    public RenderedNotification(String subject, String body, List<String> replyTo, List<String> cc, List<String> bcc) {
        this(subject, body, replyTo, cc, bcc, null);
    }

    public RenderedNotification(String subject, String body, List<String> replyTo) {
        this(subject, body, replyTo, List.of(), List.of());
    }
}
