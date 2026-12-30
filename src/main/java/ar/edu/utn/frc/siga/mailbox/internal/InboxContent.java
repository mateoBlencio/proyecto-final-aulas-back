package ar.edu.utn.frc.siga.mailbox.internal;

import ar.edu.utn.frc.siga.mailbox.dto.MailFolder;

import java.util.List;
import java.util.Set;

record InboxContent(Set<MailFolder> folders, List<StoredMail> mails) {
}
