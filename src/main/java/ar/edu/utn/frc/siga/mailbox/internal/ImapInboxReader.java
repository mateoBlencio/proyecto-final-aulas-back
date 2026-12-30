package ar.edu.utn.frc.siga.mailbox.internal;

import ar.edu.utn.frc.siga.mailbox.exception.MailboxUnavailableException;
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
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;
import java.util.Set;
import java.util.stream.Collectors;

@Slf4j
@Component
@RequiredArgsConstructor
class ImapInboxReader implements InboxReader {

    private static final String INBOX = "INBOX";
    private static final Set<String> SENT_NAMES = Set.of("sent", "sent items", "sent messages", "enviados",
            "elementos enviados");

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
    public List<StoredMail> recent() {
        return withStore(store -> {
            List<StoredMail> mails = new ArrayList<>(readFolder(store.getFolder(INBOX), false));
            Optional<Folder> sent = findSentFolder(store);
            if (sent.isPresent()) {
                mails.addAll(readFolder(sent.get(), true));
            }
            return mails;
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
    public void markSeen(Collection<MailKey> keys, boolean seen) {
        if (keys.isEmpty()) {
            return;
        }
        withStore(store -> {
            for (Map.Entry<String, List<MailKey>> group : byFolder(keys).entrySet()) {
                try (OpenFolder opened = open(store.getFolder(group.getKey()), Folder.READ_WRITE)) {
                    Folder folder = opened.folder();
                    long[] uids = group.getValue().stream().mapToLong(MailKey::uid).toArray();
                    Message[] messages = Arrays.stream(((UIDFolder) folder).getMessagesByUID(uids))
                            .filter(message -> message != null).toArray(Message[]::new);
                    folder.setFlags(messages, new Flags(Flags.Flag.SEEN), seen);
                }
            }
            return null;
        });
    }

    private List<StoredMail> readFolder(Folder source, boolean outgoing) throws MessagingException {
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
            profile.add(UIDFolder.FetchProfileItem.UID);
            folder.fetch(messages, profile);

            Instant since = clock.instant().minus(properties.getLookback());
            List<StoredMail> mails = new ArrayList<>();
            for (Message message : messages) {
                toStoredMail(folder, message, outgoing).filter(mail -> mail.sentAt().isAfter(since)).ifPresent(mails::add);
            }
            return mails;
        }
    }

    private Optional<StoredMail> toStoredMail(Folder folder, Message message, boolean inSentFolder)
            throws MessagingException {
        InternetAddress from = first(message.getFrom());
        boolean outgoing = inSentFolder || (from != null && isOwn(from.getAddress()));
        InternetAddress counterpart = outgoing ? first(message.getRecipients(Message.RecipientType.TO)) : from;
        Date date = message.getReceivedDate() == null ? message.getSentDate() : message.getReceivedDate();
        if (counterpart == null || counterpart.getAddress() == null || date == null) {
            return Optional.empty();
        }
        String[] messageId = message.getHeader("Message-ID");
        return Optional.of(new StoredMail(new MailKey(folder.getFullName(), ((UIDFolder) folder).getUID(message)),
                messageId == null ? null : messageId[0], outgoing, counterpart.getPersonal(), counterpart.getAddress(),
                message.getSubject() == null ? "" : message.getSubject(), date.toInstant(),
                outgoing || message.isSet(Flags.Flag.SEEN)));
    }

    private boolean isOwn(String address) {
        return address != null && address.equalsIgnoreCase(properties.getAddress());
    }

    private static InternetAddress first(Address[] addresses) {
        return addresses != null && addresses.length > 0 && addresses[0] instanceof InternetAddress address
                ? address : null;
    }

    private Optional<Folder> findSentFolder(Store store) throws MessagingException {
        String configured = properties.getImap().getSentFolder();
        if (configured != null && !configured.isBlank()) {
            Folder folder = store.getFolder(configured);
            return folder.exists() ? Optional.of(folder) : Optional.empty();
        }
        return Arrays.stream(store.getDefaultFolder().list("*"))
                .filter(folder -> SENT_NAMES.contains(folder.getName().toLowerCase(Locale.ROOT))).findFirst();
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
        session.put(prefix + "ssl.checkserveridentity", "true");
        return session;
    }
}
