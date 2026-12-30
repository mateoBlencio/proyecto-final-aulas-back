package ar.edu.utn.frc.siga.mailbox.internal;

import ar.edu.utn.frc.siga.mailbox.exception.MailboxUnavailableException;
import ar.edu.utn.frc.siga.mailbox.dto.MailFolder;
import jakarta.mail.Address;
import jakarta.mail.FetchProfile;
import jakarta.mail.Flags;
import jakarta.mail.Folder;
import jakarta.mail.Message;
import jakarta.mail.MessagingException;
import jakarta.mail.Session;
import jakarta.mail.Store;
import jakarta.mail.UIDFolder;
import jakarta.mail.internet.InternetAddress;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import jakarta.mail.search.AndTerm;
import jakarta.mail.search.BodyTerm;
import jakarta.mail.search.SearchTerm;
import org.eclipse.angus.mail.imap.IMAPFolder;
import org.eclipse.angus.mail.imap.IMAPMessage;
import org.eclipse.angus.mail.imap.IMAPStore;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Date;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Properties;
import java.util.Set;
import java.util.stream.Stream;
import java.util.stream.Collectors;

@Slf4j
@Component
@RequiredArgsConstructor
class ImapInboxReader implements InboxReader {

    private static final int FETCH_BYTES = 1_000_000;

    private final MailboxProperties properties;
    private final Clock clock;

    @FunctionalInterface
    private interface StoreAction<T> {
        T run(Store store) throws MessagingException, IOException;
    }

    @Override
    public boolean isConfigured() {
        String host = properties.getImap().getHost();
        return host != null && !host.isBlank();
    }

    @Override
    public InboxContent recent(Set<MailFolder> wanted) {
        return withStore(store -> {
            ImapFolders folders = new ImapFolders(store, properties.getImap());
            Set<MailFolder> found = EnumSet.noneOf(MailFolder.class);
            List<StoredMail> mails = new ArrayList<>();
            for (MailFolder place : wanted) {
                Optional<Folder> folder = folders.find(place);
                if (folder.isPresent()) {
                    found.add(place);
                    mails.addAll(readFolder(folder.get(), place));
                } else if (place == MailFolder.ARCHIVE) {
                    found.add(place);
                }
            }
            return new InboxContent(found, mails);
        });
    }

    @Override
    public Map<MailKey, MailContent> contents(Collection<MailKey> keys) {
        if (keys.isEmpty()) {
            return Map.of();
        }
        return withStore(store -> {
            Map<MailKey, MailContent> contents = new HashMap<>();
            for (Map.Entry<String, List<MailKey>> group : byFolder(keys).entrySet()) {
                try (OpenFolder opened = open(store.getFolder(group.getKey()), Folder.READ_ONLY)) {
                    Folder folder = opened.folder();
                    for (MailKey key : group.getValue()) {
                        Message message = ((UIDFolder) folder).getMessageByUID(key.uid());
                        if (message != null) {
                            contents.put(key, MailText.contentOf(message));
                        }
                    }
                }
            }
            return contents;
        });
    }

    @Override
    public Optional<MailFile> attachment(MailKey key, int index) {
        return withStore(store -> {
            try (OpenFolder opened = open(store.getFolder(key.folder()), Folder.READ_ONLY)) {
                Message message = ((UIDFolder) opened.folder()).getMessageByUID(key.uid());
                return message == null ? Optional.empty() : MailText.attachment(message, index);
            }
        });
    }

    @Override
    public Set<MailKey> search(List<String> words) {
        SearchTerm allWords = new AndTerm(words.stream().map(BodyTerm::new).toArray(SearchTerm[]::new));
        return withStore(store -> {
            ImapFolders folders = new ImapFolders(store, properties.getImap());
            Set<MailKey> found = new HashSet<>();
            for (MailFolder place : EnumSet.complementOf(EnumSet.of(MailFolder.STARRED))) {
                Optional<Folder> source = folders.find(place);
                if (source.isPresent()) {
                    try (OpenFolder opened = open(source.get(), Folder.READ_ONLY)) {
                        Folder folder = opened.folder();
                        if (folder.getMessageCount() > 0) {
                            found.addAll(keysOf(folder, folder.search(allWords)));
                        }
                    }
                }
            }
            return found;
        });
    }

    private static List<MailKey> keysOf(Folder folder, Message[] messages) throws MessagingException {
        FetchProfile profile = new FetchProfile();
        profile.add(UIDFolder.FetchProfileItem.UID);
        folder.fetch(messages, profile);
        List<MailKey> keys = new ArrayList<>();
        for (Message message : messages) {
            keys.add(new MailKey(folder.getFullName(), ((UIDFolder) folder).getUID(message)));
        }
        return keys;
    }

    @Override
    public void markSeen(Collection<MailKey> keys, boolean seen) {
        setFlag(keys, Flags.Flag.SEEN, seen);
    }

    @Override
    public void markStarred(Collection<MailKey> keys, boolean starred) {
        setFlag(keys, Flags.Flag.FLAGGED, starred);
    }

    private void setFlag(Collection<MailKey> keys, Flags.Flag flag, boolean set) {
        if (keys.isEmpty()) {
            return;
        }
        withStore(store -> {
            for (Map.Entry<String, List<MailKey>> group : byFolder(keys).entrySet()) {
                try (OpenFolder opened = open(store.getFolder(group.getKey()), Folder.READ_WRITE)) {
                    Folder folder = opened.folder();
                    folder.setFlags(messages(folder, group.getValue()), new Flags(flag), set);
                }
            }
            return null;
        });
    }

    @Override
    public void move(Collection<MailKey> keys, MailFolder target) {
        if (keys.isEmpty()) {
            return;
        }
        withStore(store -> {
            ImapFolders folders = new ImapFolders(store, properties.getImap());
            Folder destination = target == MailFolder.ARCHIVE ? folders.archive() : folders.find(target)
                    .orElseThrow(() -> new MessagingException("No existe la carpeta " + target));
            for (Map.Entry<String, List<MailKey>> group : byFolder(keys).entrySet()) {
                try (OpenFolder opened = open(store.getFolder(group.getKey()), Folder.READ_WRITE)) {
                    move((IMAPFolder) opened.folder(), messages(opened.folder(), group.getValue()), destination);
                }
            }
            return null;
        });
    }

    private static void move(IMAPFolder source, Message[] messages, Folder destination) throws MessagingException {
        if (messages.length == 0) {
            return;
        }
        if (((IMAPStore) source.getStore()).hasCapability("MOVE")) {
            source.moveMessages(messages, destination);
            return;
        }
        source.copyMessages(messages, destination);
        source.setFlags(messages, new Flags(Flags.Flag.DELETED), true);
        if (((IMAPStore) source.getStore()).hasCapability("UIDPLUS")) {
            source.expunge(messages);
        }
    }

    private static Message[] messages(Folder folder, List<MailKey> keys) throws MessagingException {
        long[] uids = keys.stream().mapToLong(MailKey::uid).toArray();
        return Arrays.stream(((UIDFolder) folder).getMessagesByUID(uids)).filter(Objects::nonNull)
                .toArray(Message[]::new);
    }

    private List<StoredMail> readFolder(Folder source, MailFolder place) throws MessagingException {
        try (OpenFolder opened = open(source, Folder.READ_ONLY)) {
            Folder folder = opened.folder();
            int total = folder.getMessageCount();
            if (total == 0) {
                return List.of();
            }
            Message[] messages = folder.getMessages(Math.max(1, total - properties.getMaxMessages() + 1), total);
            FetchProfile profile = new FetchProfile();
            profile.add(FetchProfile.Item.ENVELOPE);
            profile.add(FetchProfile.Item.FLAGS);
            profile.add(FetchProfile.Item.CONTENT_INFO);
            profile.add(UIDFolder.FetchProfileItem.UID);
            folder.fetch(messages, profile);

            Instant since = clock.instant().minus(properties.getLookback());
            List<StoredMail> mails = new ArrayList<>();
            for (Message message : messages) {
                toStoredMail(folder, message, place).filter(mail -> mail.sentAt().isAfter(since)).ifPresent(mails::add);
            }
            return mails;
        }
    }

    private Optional<StoredMail> toStoredMail(Folder folder, Message message, MailFolder place)
            throws MessagingException {
        if (message.isSet(Flags.Flag.DELETED)) {
            return Optional.empty();
        }
        InternetAddress from = first(message.getFrom());
        InternetAddress to = first(message.getRecipients(Message.RecipientType.TO));
        boolean outgoing = place == MailFolder.SENT
                || (from != null && isOwn(from.getAddress()) && to != null && !isOwn(to.getAddress()));
        InternetAddress counterpart = outgoing ? to : from;
        Date date = message.getReceivedDate() == null ? message.getSentDate() : message.getReceivedDate();
        if (counterpart == null || counterpart.getAddress() == null || date == null) {
            return Optional.empty();
        }
        return Optional.of(new StoredMail(place, new MailKey(folder.getFullName(), ((UIDFolder) folder).getUID(message)),
                ((IMAPMessage) message).getMessageID(), outgoing, counterpart.getPersonal(), counterpart.getAddress(),
                message.getSubject() == null ? "" : message.getSubject(), date.toInstant(),
                outgoing || message.isSet(Flags.Flag.SEEN), message.isSet(Flags.Flag.FLAGGED),
                MailText.hasAttachments(message), copies(message, counterpart)));
    }

    private List<String> copies(Message message, InternetAddress counterpart) throws MessagingException {
        return Stream.of(Message.RecipientType.TO, Message.RecipientType.CC).flatMap(type -> addresses(message, type))
                .filter(address -> !isOwn(address) && !address.equalsIgnoreCase(counterpart.getAddress()))
                .distinct().toList();
    }

    private static Stream<String> addresses(Message message, Message.RecipientType type) {
        try {
            Address[] addresses = message.getRecipients(type);
            return addresses == null ? Stream.empty() : Arrays.stream(addresses)
                    .filter(InternetAddress.class::isInstance).map(address -> ((InternetAddress) address).getAddress())
                    .filter(Objects::nonNull);
        } catch (MessagingException e) {
            return Stream.empty();
        }
    }

    private boolean isOwn(String address) {
        return address != null && address.equalsIgnoreCase(properties.getAddress());
    }

    private static InternetAddress first(Address[] addresses) {
        return addresses != null && addresses.length > 0 && addresses[0] instanceof InternetAddress address
                ? address : null;
    }

    private static OpenFolder open(Folder folder, int mode) throws MessagingException {
        folder.open(mode);
        return new OpenFolder(folder);
    }

    /** {@code Folder.close()} elimina los correos que otro programa dejó marcados para borrar; {@code close(false)} no. */
    private record OpenFolder(Folder folder) implements AutoCloseable {

        @Override
        public void close() throws MessagingException {
            folder.close(false);
        }
    }

    private static Map<String, List<MailKey>> byFolder(Collection<MailKey> keys) {
        return keys.stream().collect(Collectors.groupingBy(MailKey::folder));
    }

    private <T> T withStore(StoreAction<T> action) {
        MailboxProperties.Imap imap = properties.getImap();
        String protocol = imap.isSsl() ? "imaps" : "imap";
        try (Store store = Session.getInstance(sessionProperties(protocol, imap)).getStore(protocol)) {
            store.connect(imap.getHost(), imap.getPort(), imap.getUsername(), imap.getPassword());
            return action.run(store);
        } catch (MessagingException | IOException e) {
            log.warn("La casilla de correo no respondió: {}", e.getClass().getSimpleName());
            throw new MailboxUnavailableException(e);
        }
    }

    private static Properties sessionProperties(String protocol, MailboxProperties.Imap imap) {
        String prefix = "mail." + protocol + ".";
        Properties session = new Properties();
        session.put(prefix + "connectiontimeout", String.valueOf(imap.getConnectTimeout().toMillis()));
        session.put(prefix + "timeout", String.valueOf(imap.getReadTimeout().toMillis()));
        session.put(prefix + "peek", "true");
        session.put(prefix + "fetchsize", String.valueOf(FETCH_BYTES));
        session.put(prefix + "ssl.checkserveridentity", "true");
        return session;
    }
}
