package ar.edu.utn.frc.siga.mailbox.internal;

import java.time.Instant;

record StoredMail(MailKey key, String messageId, boolean outgoing, String name, String email, String subject,
                  Instant sentAt, boolean seen) {
}
