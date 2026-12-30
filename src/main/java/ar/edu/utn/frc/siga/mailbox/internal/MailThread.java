package ar.edu.utn.frc.siga.mailbox.internal;

import ar.edu.utn.frc.siga.common.util.Zones;
import ar.edu.utn.frc.siga.mailbox.dto.MailFilter;
import ar.edu.utn.frc.siga.mailbox.dto.MailFolder;
import ar.edu.utn.frc.siga.notification.api.SentMail;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

record MailThread(MailThreadKey key, List<Entry> entries) {

    private static final List<MailFolder> FOLDERS_BY_PRIORITY =
            List.of(MailFolder.INBOX, MailFolder.ARCHIVE, MailFolder.SENT, MailFolder.SPAM, MailFolder.TRASH);

    record Entry(StoredMail stored, SentMail sent) {

        Instant at() {
            return stored == null ? sent.at() : stored.sentAt();
        }

        LocalDate day() {
            return LocalDate.ofInstant(at(), Zones.LOCAL);
        }

        boolean withAttachments() {
            return stored == null ? sent.attachments() : stored.attachments();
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

        boolean starred() {
            return stored != null && stored.starred();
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
            case INBOX -> hasReceivedIn(MailFolder.INBOX);
            case SENT -> inConversations() && entries.stream().anyMatch(Entry::outgoing);
            case STARRED -> inConversations() && starred();
            case ARCHIVE -> !isIn(MailFolder.INBOX) && hasReceivedIn(MailFolder.ARCHIVE);
            case SPAM -> key.area() == MailArea.SPAM;
            case TRASH -> key.area() == MailArea.TRASH;
        };
    }

    MailFolder folder() {
        return FOLDERS_BY_PRIORITY.stream().filter(this::isIn).findFirst().orElse(MailFolder.INBOX);
    }

    private boolean hasReceivedIn(MailFolder place) {
        return entries.stream().anyMatch(entry -> !entry.outgoing() && entry.stored().place() == place);
    }

    boolean awaitsReply() {
        return !last().outgoing();
    }

    boolean matches(MailFilter filter) {
        return (!filter.unread() || unread())
                && (!filter.awaitsReply() || awaitsReply())
                && (!filter.withAttachments() || withAttachments())
                && (!filter.withRequest() || key.itemId() != null)
                && entries.stream().map(Entry::day).anyMatch(day ->
                        (filter.from() == null || !day.isBefore(filter.from()))
                                && (filter.to() == null || !day.isAfter(filter.to())));
    }

    boolean withAttachments() {
        return entries.stream().anyMatch(Entry::withAttachments);
    }

    Optional<Entry> entry(String messageId) {
        return entries.stream().filter(entry -> entry.id().equals(messageId)).findFirst();
    }

    boolean starred() {
        return entries.stream().anyMatch(Entry::starred);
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

    List<MailKey> keysToMove(MailFolder target) {
        return entries.stream().filter(entry -> !entry.outgoing() && entry.stored().place() != target)
                .map(entry -> entry.stored().key()).toList();
    }

    List<MailKey> ownKeysOutsideSent() {
        return entries.stream().filter(entry -> !inConversations() && entry.outgoing())
                .map(entry -> entry.stored().key()).toList();
    }

    List<MailKey> keysToStar(boolean star) {
        return star ? entries.reversed().stream().filter(entry -> !entry.outgoing()).limit(1)
                .map(entry -> entry.stored().key()).toList()
                : entries.stream().filter(Entry::starred).map(entry -> entry.stored().key()).toList();
    }

    List<MailKey> keysToMark(boolean seen) {
        List<Entry> incoming = entries.reversed().stream().filter(entry -> !entry.outgoing()).toList();
        return (seen ? incoming.stream().filter(Entry::unread) : incoming.stream().limit(1))
                .map(entry -> entry.stored().key()).toList();
    }
}
