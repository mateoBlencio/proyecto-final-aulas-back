package ar.edu.utn.frc.siga.mailbox.internal;

import java.util.Collection;
import java.util.List;
import java.util.Map;

interface InboxReader {

    boolean isConfigured();

    List<StoredMail> recent();

    Map<MailKey, MailContent> contents(Collection<MailKey> keys);

    void markSeen(Collection<MailKey> keys, boolean seen);
}
