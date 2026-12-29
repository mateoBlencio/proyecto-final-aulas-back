package ar.edu.utn.frc.siga.mailbox.internal;

import ar.edu.utn.frc.siga.mailbox.dto.MailFolder;
import ar.edu.utn.frc.siga.mailbox.dto.request.NewMailRequestDto;
import ar.edu.utn.frc.siga.mailbox.dto.response.MailThreadDto;
import ar.edu.utn.frc.siga.mailbox.dto.response.MailboxDto;

public interface MailboxService {

    MailboxDto list(MailFolder folder, String q, int page, int size);

    MailThreadDto thread(String id);

    void markSeen(String id, boolean seen);

    MailThreadDto reply(String id, String body, String authorEmail);

    MailThreadDto send(NewMailRequestDto mail, String authorEmail);
}
