package ar.edu.utn.frc.siga.mailbox.internal;

import ar.edu.utn.frc.siga.mailbox.dto.MailFilter;
import ar.edu.utn.frc.siga.mailbox.dto.MailFolder;
import ar.edu.utn.frc.siga.mailbox.dto.MailThreadAction;
import ar.edu.utn.frc.siga.mailbox.dto.request.NewMailRequestDto;
import ar.edu.utn.frc.siga.mailbox.dto.response.MailThreadDto;
import ar.edu.utn.frc.siga.mailbox.dto.response.MailboxDto;

import java.util.List;

public interface MailboxService {

    MailboxDto list(MailFolder folder, String q, MailFilter filter, int page, int size);

    MailThreadDto thread(String id);

    void apply(List<String> ids, MailThreadAction action);

    MailThreadDto reply(String id, String body, String authorEmail);

    MailThreadDto send(NewMailRequestDto mail, String authorEmail);
}
