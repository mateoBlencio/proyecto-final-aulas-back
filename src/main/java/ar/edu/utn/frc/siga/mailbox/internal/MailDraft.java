package ar.edu.utn.frc.siga.mailbox.internal;

import ar.edu.utn.frc.siga.common.model.TimestampedEntity;
import ar.edu.utn.frc.siga.mailbox.dto.request.MailDraftRequestDto;
import ar.edu.utn.frc.siga.mailbox.dto.response.MailDraftDto;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.util.List;

@Entity
@Table(name = "correo_borrador")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class MailDraft extends TimestampedEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id_correo_borrador")
    private Long id;

    @Column(name = "autor", nullable = false, updatable = false, length = 150)
    private String author;

    @Column(name = "conversacion", length = 60)
    private String threadId;

    @Column(name = "reenvio_de", length = 60)
    private String forwardedThreadId;

    @Column(name = "reenvio_correo", length = 300)
    private String forwardedMessageId;

    @Column(name = "destinatario", nullable = false, length = 150)
    private String recipient;

    @Column(name = "cc", nullable = false, columnDefinition = "text")
    private String cc;

    @Column(name = "cco", nullable = false, columnDefinition = "text")
    private String bcc;

    @Column(name = "asunto", nullable = false, length = 200)
    private String subject;

    @Column(name = "cuerpo", nullable = false, columnDefinition = "text")
    private String body;

    MailDraft(String author, MailDraftRequestDto draft) {
        this.author = author;
        update(draft);
    }

    void update(MailDraftRequestDto draft) {
        this.threadId = draft.threadId();
        this.forwardedThreadId = draft.forwardedThreadId();
        this.forwardedMessageId = draft.forwardedMessageId();
        this.recipient = text(draft.to());
        this.cc = join(draft.cc());
        this.bcc = join(draft.bcc());
        this.subject = text(draft.subject());
        this.body = OutgoingHtml.clean(draft.body());
    }

    MailDraftDto toDto() {
        return new MailDraftDto(id, threadId, forwardedThreadId, forwardedMessageId, recipient, split(cc), split(bcc),
                subject, body, getUpdatedAt());
    }

    private static String text(String value) {
        return value == null ? "" : value.strip();
    }

    private static String join(List<String> addresses) {
        return addresses == null ? "" : String.join(",", addresses);
    }

    private static List<String> split(String addresses) {
        return addresses.isEmpty() ? List.of() : List.of(addresses.split(","));
    }
}
