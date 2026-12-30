package ar.edu.utn.frc.siga.mailbox.internal;

import ar.edu.utn.frc.siga.mailbox.dto.MailFolder;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

interface InboxReader {

    boolean isConfigured();

    InboxContent recent(Set<MailFolder> wanted);

    Map<MailKey, MailContent> contents(Collection<MailKey> keys);

    Optional<MailFile> attachment(MailKey key, int index);

    Set<MailKey> search(List<String> words);

    void markSeen(Collection<MailKey> keys, boolean seen);

    void markStarred(Collection<MailKey> keys, boolean starred);

    void move(Collection<MailKey> keys, MailFolder target);
}
