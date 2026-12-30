package ar.edu.utn.frc.siga.mailbox.internal;

import ar.edu.utn.frc.siga.common.exception.ResourceNotFoundException;
import ar.edu.utn.frc.siga.mailbox.dto.MailFilter;
import ar.edu.utn.frc.siga.mailbox.dto.MailFolder;
import ar.edu.utn.frc.siga.mailbox.dto.MailReception;
import ar.edu.utn.frc.siga.mailbox.dto.MailThreadAction;
import ar.edu.utn.frc.siga.mailbox.dto.request.NewMailRequestDto;
import ar.edu.utn.frc.siga.mailbox.dto.response.MailAttachmentDto;
import ar.edu.utn.frc.siga.mailbox.dto.response.MailMessageDto;
import ar.edu.utn.frc.siga.mailbox.dto.response.MailThreadDto;
import ar.edu.utn.frc.siga.mailbox.dto.response.MailThreadSummaryDto;
import ar.edu.utn.frc.siga.mailbox.dto.response.MailboxDto;
import ar.edu.utn.frc.siga.mailbox.exception.MailNotAnswerableException;
import ar.edu.utn.frc.siga.mailbox.exception.MailNotSentException;
import ar.edu.utn.frc.siga.mailbox.exception.MailboxUnavailableException;
import ar.edu.utn.frc.siga.notification.api.NotificationAttachment;
import ar.edu.utn.frc.siga.notification.api.NotificationRecipient;
import ar.edu.utn.frc.siga.notification.api.NotificationRequest;
import ar.edu.utn.frc.siga.notification.api.NotificationSender;
import ar.edu.utn.frc.siga.notification.api.NotificationTemplate;
import ar.edu.utn.frc.siga.notification.api.SentMail;
import ar.edu.utn.frc.siga.notification.api.SentMailContent;
import ar.edu.utn.frc.siga.notification.api.SentMailQuery;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.text.Normalizer;
import java.time.Clock;
import java.time.Instant;
import java.util.Arrays;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
class MailboxServiceImpl implements MailboxService {

    private static final Set<NotificationTemplate> SHOWN_TEMPLATES =
            Set.of(NotificationTemplate.ROOM_REQUEST_RESOLVED, NotificationTemplate.MAILBOX_MESSAGE);
    private static final InboxContent ONLY_SENT = new InboxContent(Set.of(), List.of());
    private static final Set<MailFolder> STORED_FOLDERS =
            EnumSet.complementOf(EnumSet.of(MailFolder.STARRED));
    private static final int PREVIEW_LENGTH = 140;
    private static final long MAX_CACHED_CHARS = 50_000_000;

    private final InboxReader inbox;
    private final SentMailQuery sentMails;
    private final NotificationSender sender;
    private final MailDraftService drafts;
    private final MailboxProperties properties;
    private final Clock clock;

    private final Map<MailKey, MailContent> contents = new LinkedHashMap<>(16, 0.75f, true);
    private Snapshot snapshot;

    private record Snapshot(Instant readAt, MailReception reception, InboxContent content) {
    }

    private record Bodies(Map<MailKey, MailContent> stored, Map<Long, SentMailContent> sent) {

        MailContent of(MailThread.Entry entry) {
            MailContent content = entry.stored() == null ? written(sent.get(entry.sent().id()))
                    : stored.get(entry.stored().key());
            return content == null ? new MailContent("", List.of()) : content;
        }

        private static MailContent written(SentMailContent mail) {
            return mail == null ? null : new MailContent(mail.text(), mail.attachments().stream()
                    .map(file -> new MailAttachmentDto(file.name(), file.size())).toList(),
                    mail.html() == null ? null : MailHtml.of(mail.html(), Map.of()));
        }

        List<String> ccOf(MailThread.Entry entry) {
            if (entry.stored() != null) {
                return entry.stored().cc();
            }
            SentMailContent mail = sent.get(entry.sent().id());
            return mail == null ? List.of() : mail.cc();
        }

        String quotedOf(MailThread.Entry entry) {
            SentMailContent mail = sent.get(entry.sent().id());
            return mail == null ? null : mail.quoted();
        }
    }

    @Override
    public MailboxDto list(MailFolder folder, String q, MailFilter filter, int page, int size) {
        Snapshot current = snapshot();
        List<MailThread> all = threads(current);
        List<MailThread> inFolder = all.stream()
                .filter(thread -> thread.isIn(folder) && thread.matches(filter))
                .toList();
        List<MailThread> matching = inFolder.stream().filter(matching(inFolder, q)).toList();
        List<MailThread> shown = matching.stream().skip((long) page * size).limit(size).toList();
        Bodies bodies = previews(shown.stream().map(MailThread::last).toList());
        return new MailboxDto(properties.getAddress(), current.reception(), folders(current), unread(all, MailFolder.INBOX),
                unread(all, MailFolder.SPAM), matching.size(),
                shown.stream().map(thread -> toSummary(thread, bodies)).toList());
    }

    @Override
    public MailThreadDto thread(String id) {
        List<MailThread> all = threads(snapshot());
        MailThread thread = find(all, id);
        Bodies bodies = bodies(thread.entries());
        return new MailThreadDto(id, thread.folder(), spamIdOf(all, thread), thread.subject(), thread.key().itemId(),
                thread.starred(), thread.name(), thread.email(),
                thread.entries().stream().map(entry -> toMessage(entry, bodies)).toList());
    }

    @Override
    public void apply(List<String> ids, MailThreadAction action) {
        List<MailThread> threads = threads(snapshot()).stream().filter(thread -> ids.contains(thread.key().id()))
                .toList();
        if (threads.isEmpty()) {
            throw ResourceNotFoundException.of("MailThread", ids.getFirst());
        }
        switch (action) {
            case READ -> inbox.markSeen(keys(threads, thread -> thread.keysToMark(true)), true);
            case UNREAD -> inbox.markSeen(keys(threads, thread -> thread.keysToMark(false)), false);
            case STAR -> inbox.markStarred(keys(threads, thread -> thread.keysToStar(true)), true);
            case UNSTAR -> inbox.markStarred(keys(threads, thread -> thread.keysToStar(false)), false);
            case ARCHIVE -> move(threads, MailFolder.ARCHIVE);
            case SPAM -> move(threads, MailFolder.SPAM);
            case TRASH -> move(threads, MailFolder.TRASH);
            case RESTORE -> {
                move(threads, MailFolder.INBOX);
                inbox.move(keys(threads, MailThread::ownKeysOutsideSent), MailFolder.SENT);
            }
        }
        forgetSnapshot();
    }

    private void move(List<MailThread> threads, MailFolder target) {
        inbox.move(keys(threads, thread -> thread.keysToMove(target)), target);
    }

    private static List<MailKey> keys(List<MailThread> threads, Function<MailThread, List<MailKey>> toKeys) {
        return threads.stream().map(toKeys).flatMap(List::stream).toList();
    }

    private static List<MailFolder> folders(Snapshot current) {
        Set<MailFolder> folders = EnumSet.of(MailFolder.INBOX, MailFolder.SENT);
        folders.addAll(current.content().folders());
        if (current.reception() == MailReception.AVAILABLE) {
            folders.add(MailFolder.STARRED);
        }
        return List.copyOf(folders);
    }

    private static long unread(List<MailThread> threads, MailFolder folder) {
        return threads.stream().filter(thread -> thread.isIn(folder) && thread.unread()).count();
    }

    private static String spamIdOf(List<MailThread> threads, MailThread thread) {
        if (!thread.inConversations()) {
            return null;
        }
        MailThreadKey spam = thread.key().in(MailArea.SPAM);
        return threads.stream().map(MailThread::key).filter(spam::equals).findFirst().map(MailThreadKey::id).orElse(null);
    }

    @Override
    public MailFile attachment(String id, String messageId, int index) {
        MailThread.Entry entry = findEntry(threads(snapshot()), id, messageId);
        return read(entry, index).orElseThrow(() -> ResourceNotFoundException.of("MailAttachment", messageId));
    }

    @Override
    public MailThreadDto send(NewMailRequestDto mail, List<MailFile> files, String authorEmail) {
        List<MailThread> threads = threads(snapshot());
        MailThread answered = mail.threadId() == null ? null : answerable(threads, mail.threadId());
        String to = mail.to().strip();
        String name = answered != null && answered.email().equalsIgnoreCase(to) ? answered.name() : null;
        Map<String, Object> model = new HashMap<>();
        String subject = mail.subject().strip();
        model.put("asunto", subject);
        model.put("contenido", OutgoingHtml.forMail(mail.body()));
        List<MailFile> attached = new ArrayList<>(files);
        if (mail.forwarded() != null) {
            MailThread.Entry original = findEntry(threads, mail.forwarded().threadId(), mail.forwarded().messageId());
            MailContent content = bodies(List.of(original)).of(original);
            model.put("citado", ForwardedMail.lines(original, content.text(), properties.getAddress()));
            if (mail.forwarded().withAttachments()) {
                for (int i = 0; i < content.attachments().size(); i++) {
                    read(original, i).ifPresent(attached::add);
                }
            }
        }
        MailFiles.requireFits(attached);
        int queued = sender.send(new NotificationRequest(NotificationTemplate.MAILBOX_MESSAGE,
                List.of(new NotificationRecipient(name, to)), model, "mailbox:" + UUID.randomUUID(), List.of(),
                mail.cc(), mail.bcc(), answered == null ? null : answered.lastIncomingMessageId(), authorEmail, attached.stream()
                .map(file -> new NotificationAttachment(file.name(), file.contentType(), file.content())).toList()))
                .queued();
        if (queued == 0) {
            throw new MailNotSentException();
        }
        if (mail.draftId() != null) {
            drafts.delete(mail.draftId(), authorEmail);
        }
        return thread(MailThreadKey.of(MailArea.CONVERSATIONS, subject, to).id());
    }

    private static MailThread answerable(List<MailThread> threads, String id) {
        MailThread thread = find(threads, id);
        if (!thread.inConversations()) {
            throw new MailNotAnswerableException();
        }
        return thread;
    }

    private static MailThread.Entry findEntry(List<MailThread> threads, String id, String messageId) {
        return find(threads, id).entry(messageId)
                .orElseThrow(() -> ResourceNotFoundException.of("MailMessage", messageId));
    }

    private Optional<MailFile> read(MailThread.Entry entry, int index) {
        if (entry.stored() != null) {
            return inbox.attachment(entry.stored().key(), index);
        }
        return sentMails.attachment(entry.sent().id(), index)
                .map(file -> new MailFile(file.name(), file.contentType(), file.content()));
    }

    private static MailThread find(List<MailThread> threads, String id) {
        return threads.stream().filter(thread -> thread.key().id().equals(id)).findFirst()
                .orElseThrow(() -> ResourceNotFoundException.of("MailThread", id));
    }

    private List<MailThread> threads(Snapshot current) {
        List<MailThread.Entry> entries = new ArrayList<>();
        current.content().mails().forEach(mail -> entries.add(new MailThread.Entry(mail, null)));
        for (SentMail mail : sentMails.findSince(SHOWN_TEMPLATES, clock.instant().minus(properties.getLookback()))) {
            entries.add(new MailThread.Entry(null, mail));
        }
        return entries.stream().sorted(Comparator.comparing(MailThread.Entry::at))
                .collect(Collectors.groupingBy(entry -> MailThreadKey.of(entry.area(), entry.subject(), entry.email())))
                .entrySet().stream().map(group -> new MailThread(group.getKey(), group.getValue()))
                .sorted(Comparator.comparing((MailThread thread) -> thread.last().at()).reversed()).toList();
    }

    private synchronized Snapshot snapshot() {
        Instant now = clock.instant();
        if (snapshot == null || !now.isBefore(snapshot.readAt().plus(properties.getRefreshInterval()))) {
            snapshot = read(now);
        }
        return snapshot;
    }

    private Snapshot read(Instant now) {
        if (!inbox.isConfigured()) {
            return new Snapshot(now, MailReception.NOT_CONFIGURED, ONLY_SENT);
        }
        try {
            return new Snapshot(now, MailReception.AVAILABLE, inbox.recent(STORED_FOLDERS));
        } catch (MailboxUnavailableException e) {
            return new Snapshot(now, MailReception.UNAVAILABLE, ONLY_SENT);
        }
    }

    private synchronized void forgetSnapshot() {
        snapshot = null;
    }

    private Bodies previews(List<MailThread.Entry> entries) {
        try {
            return bodies(entries);
        } catch (MailboxUnavailableException e) {
            return new Bodies(Map.of(), Map.of());
        }
    }

    private Bodies bodies(List<MailThread.Entry> entries) {
        List<MailKey> keys = entries.stream().map(MailThread.Entry::stored).filter(Objects::nonNull)
                .map(StoredMail::key).toList();
        List<Long> sentIds = entries.stream().map(MailThread.Entry::sent).filter(Objects::nonNull)
                .map(SentMail::id).toList();
        return new Bodies(storedContents(keys), sentMails.contents(sentIds));
    }

    private Map<MailKey, MailContent> storedContents(Collection<MailKey> keys) {
        Map<MailKey, MailContent> found = new HashMap<>();
        List<MailKey> missing = new ArrayList<>();
        synchronized (contents) {
            for (MailKey key : keys) {
                MailContent known = contents.get(key);
                if (known == null) {
                    missing.add(key);
                } else {
                    found.put(key, known);
                }
            }
        }
        if (!missing.isEmpty()) {
            Map<MailKey, MailContent> read = inbox.contents(missing);
            found.putAll(read);
            synchronized (contents) {
                contents.putAll(read);
                forgetOldestContents();
            }
        }
        return found;
    }

    private void forgetOldestContents() {
        long cached = contents.values().stream().mapToLong(MailContent::weight).sum();
        Iterator<MailContent> oldest = contents.values().iterator();
        while (cached > MAX_CACHED_CHARS) {
            cached -= oldest.next().weight();
            oldest.remove();
        }
    }

    private Predicate<MailThread> matching(List<MailThread> threads, String q) {
        if (q == null || q.isBlank()) {
            return thread -> true;
        }
        List<String> words = List.of(plain(q.strip()).split("\\s+"));
        Set<MailKey> received = searchReceived(List.of(q.strip().split("\\s+")));
        Set<Long> sent = searchSent(threads, words);
        return thread -> containsAll(String.join(" ", thread.subject(), thread.name(), thread.email()), words)
                || thread.entries().stream().anyMatch(entry -> entry.stored() == null
                        ? sent.contains(entry.sent().id()) : received.contains(entry.stored().key()));
    }

    private Set<MailKey> searchReceived(List<String> words) {
        try {
            return inbox.isConfigured() ? inbox.search(words) : Set.of();
        } catch (MailboxUnavailableException e) {
            return Set.of();
        }
    }

    private Set<Long> searchSent(List<MailThread> threads, List<String> words) {
        Set<Long> ids = threads.stream().flatMap(thread -> thread.entries().stream()).filter(e -> e.stored() == null)
                .map(entry -> entry.sent().id()).collect(Collectors.toSet());
        return sentMails.contents(ids).entrySet().stream()
                .filter(mail -> containsAll(mail.getValue().text() + " " + mail.getValue().quoted(), words))
                .map(Map.Entry::getKey).collect(Collectors.toSet());
    }

    private static boolean containsAll(String text, List<String> words) {
        return words.stream().allMatch(plain(text)::contains);
    }

    private static String plain(String text) {
        return Normalizer.normalize(text, Normalizer.Form.NFD).replaceAll("\\p{M}+", "").toLowerCase(Locale.ROOT);
    }

    private static MailThreadSummaryDto toSummary(MailThread thread, Bodies bodies) {
        MailThread.Entry last = thread.last();
        return new MailThreadSummaryDto(thread.key().id(), thread.subject(), thread.key().itemId(), thread.name(),
                thread.email(), preview(bodies.of(last).text()), last.at(), thread.entries().size(), thread.unread(),
                thread.awaitsReply(), thread.received(), thread.starred(), thread.withAttachments());
    }

    private static String preview(String text) {
        String line = MailText.splitQuoted(text).body().replaceAll("\\s+", " ").strip();
        return line.length() > PREVIEW_LENGTH ? line.substring(0, PREVIEW_LENGTH) : line;
    }

    private static MailMessageDto toMessage(MailThread.Entry entry, Bodies bodies) {
        MailContent content = bodies.of(entry);
        MailHtml.Rendered html = content.html() == null ? new MailHtml.Rendered(null, null, false) : content.html();
        if (entry.stored() == null) {
            return new MailMessageDto(entry.id(), true, entry.at(), bodies.ccOf(entry), content.text(),
                    bodies.quotedOf(entry), html.html(), null, false, content.attachments(),
                    entry.sent().status(), entry.sent().requestedBy());
        }
        MailText.Split split = MailText.splitQuoted(content.text());
        return new MailMessageDto(entry.id(), entry.outgoing(), entry.at(), bodies.ccOf(entry), split.body(), split.quoted(),
                html.html(), html.quoted(), html.remoteImages(), content.attachments(), null, null);
    }
}
