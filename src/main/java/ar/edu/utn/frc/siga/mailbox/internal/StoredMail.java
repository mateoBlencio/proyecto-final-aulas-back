package ar.edu.utn.frc.siga.mailbox.internal;

import ar.edu.utn.frc.siga.mailbox.dto.MailFolder;

import java.time.Instant;
import java.util.List;

record StoredMail(MailFolder place, MailKey key, String messageId, boolean outgoing, String name, String email,
                  String subject, Instant sentAt, boolean seen, boolean starred, boolean attachments, List<String> cc) {
}
