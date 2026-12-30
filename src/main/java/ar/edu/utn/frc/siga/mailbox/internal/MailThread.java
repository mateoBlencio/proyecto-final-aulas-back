package ar.edu.utn.frc.siga.mailbox.internal;

import ar.edu.utn.frc.siga.mailbox.dto.MailFolder;
import ar.edu.utn.frc.siga.notification.api.SentMail;

import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;

record MailThread(MailThreadKey key, List<Entry> entries) {

    record Entry(StoredMail stored, SentMail sent) {

        Instant at() {
            return stored == null ? sent.at() : stored.sentAt();
        }

        MailArea area() {
            return stored == null ? MailArea.CONVERSATIONS : MailArea.of(stored.place());
        }

        boolean outgoing() {
            return stored == null || stored.outgoing();
        }

        boolean unread() {
            return stored != null && !stored.outgoing() && !stored.seen();
        }

        String subject() {
            return stored == null ? sent.subject() : stored.subject();
        }

        String email() {
            return stored == null ? sent.recipient() : stored.email();
        }

        String name() {
            return stored == null ? sent.recipientName() : stored.name();
        }

        String id() {
            return stored == null ? "siga-" + sent.id() : stored.key().folder() + "-" + stored.key().uid();
        }
    }

    Entry last() {
        return entries.getLast();
    }

    String subject() {
        return MailThreadKey.baseSubject(entries.getFirst().subject());
    }

    String email() {
        return entries.getFirst().email();
    }

    String name() {
        return entries.stream().map(Entry::name).filter(Objects::nonNull).filter(name -> !name.isBlank())
                .findFirst().orElse(email());
    }

    boolean isIn(MailFolder folder) {
        return switch (folder) {
            case INBOX -> inConversations() && entries.stream()
                    .anyMatch(entry -> !entry.outgoing() && entry.stored().place() == MailFolder.INBOX);
            case SENT -> inConversations() && entries.stream().anyMatch(Entry::outgoing);
            case SPAM -> key.area() == MailArea.SPAM;
        };
    }

    MailFolder folder() {
        return Arrays.stream(MailFolder.values()).filter(this::isIn).findFirst().orElse(MailFolder.INBOX);
    }

    boolean inConversations() {
        return key.area() == MailArea.CONVERSATIONS;
    }

    boolean received() {
        return entries.stream().anyMatch(entry -> !entry.outgoing());
    }

    boolean unread() {
        return entries.stream().anyMatch(Entry::unread);
    }

    String lastIncomingMessageId() {
        return entries.reversed().stream().filter(entry -> !entry.outgoing()).findFirst()
                .map(entry -> entry.stored().messageId()).orElse(null);
    }

    List<MailKey> receivedKeys() {
        return entries.stream().filter(entry -> !entry.outgoing()).map(entry -> entry.stored().key()).toList();
    }

    List<MailKey> keysToMark(boolean seen) {
        List<Entry> incoming = entries.reversed().stream().filter(entry -> !entry.outgoing()).toList();
        return (seen ? incoming.stream().filter(Entry::unread) : incoming.stream().limit(1))
                .map(entry -> entry.stored().key()).toList();
    }
}
