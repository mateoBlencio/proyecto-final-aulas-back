package ar.edu.utn.frc.siga.mailbox.internal;

import ar.edu.utn.frc.siga.mailbox.dto.MailFolder;
import jakarta.mail.Folder;
import jakarta.mail.MessagingException;
import jakarta.mail.Store;
import org.eclipse.angus.mail.imap.IMAPFolder;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

final class ImapFolders {

    private record Role(String attribute, Set<String> names) {
    }

    private static final String INBOX = "INBOX";
    private static final Map<MailFolder, Role> ROLES = Map.of(
            MailFolder.SENT, new Role("\\Sent",
                    Set.of("sent", "sent items", "sent messages", "enviados", "elementos enviados")),
            MailFolder.SPAM, new Role("\\Junk",
                    Set.of("spam", "junk", "junk e-mail", "junk email", "junk mail", "bulk mail", "correo no deseado",
                            "correo basura", "no deseado", "no deseados")),
            MailFolder.ARCHIVE, new Role("\\Archive", Set.of("archive", "archives", "archivo", "archivados")),
            MailFolder.TRASH, new Role("\\Trash",
                    Set.of("trash", "deleted items", "deleted messages", "papelera", "papelera de reciclaje", "basura",
                            "elementos eliminados", "eliminados")));

    private final Store store;
    private final MailboxProperties.Imap properties;
    private List<Folder> listed;

    ImapFolders(Store store, MailboxProperties.Imap properties) {
        this.store = store;
        this.properties = properties;
    }

    Optional<Folder> find(MailFolder place) throws MessagingException {
        if (place == MailFolder.INBOX) {
            return Optional.of(store.getFolder(INBOX));
        }
        String configured = configuredName(place);
        if (configured != null && !configured.isBlank()) {
            Folder folder = store.getFolder(configured);
            return folder.exists() ? Optional.of(folder) : Optional.empty();
        }
        Role role = ROLES.get(place);
        for (Folder folder : listed()) {
            if (folder instanceof IMAPFolder imap && imap.getAttributes() != null
                    && Arrays.stream(imap.getAttributes()).anyMatch(role.attribute()::equalsIgnoreCase)) {
                return Optional.of(folder);
            }
        }
        return listed().stream().filter(folder -> role.names().contains(folder.getName().toLowerCase(Locale.ROOT)))
                .findFirst();
    }

    /** Archivar no puede fallar porque la casilla nunca tuvo la carpeta; Spam y Papelera las define el servidor. */
    Folder archive() throws MessagingException {
        Optional<Folder> existing = find(MailFolder.ARCHIVE);
        if (existing.isPresent()) {
            return existing.get();
        }
        String configured = configuredName(MailFolder.ARCHIVE);
        String name = configured == null || configured.isBlank() ? "Archive" : configured;
        Optional<Folder> sibling = find(MailFolder.SENT);
        Folder created = sibling.isPresent() && name.equals("Archive")
                ? sibling.get().getParent().getFolder(name) : store.getFolder(name);
        if (!created.create(Folder.HOLDS_MESSAGES)) {
            throw new MessagingException("No se pudo crear la carpeta de archivo");
        }
        return created;
    }

    private String configuredName(MailFolder place) {
        return switch (place) {
            case SENT -> properties.getSentFolder();
            case SPAM -> properties.getSpamFolder();
            case ARCHIVE -> properties.getArchiveFolder();
            case TRASH -> properties.getTrashFolder();
            case INBOX, STARRED -> null;
        };
    }

    private List<Folder> listed() throws MessagingException {
        if (listed == null) {
            listed = List.of(store.getDefaultFolder().list("*"));
        }
        return listed;
    }
}
