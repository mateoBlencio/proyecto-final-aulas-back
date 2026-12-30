package ar.edu.utn.frc.siga.mailbox.dto.response;

import ar.edu.utn.frc.siga.mailbox.dto.MailFolder;
import ar.edu.utn.frc.siga.mailbox.dto.MailReception;

import java.util.List;

public record MailboxDto(String address, MailReception reception, List<MailFolder> folders, long unreadThreads,
                         long unreadSpam, long totalThreads,
                         List<MailThreadSummaryDto> threads) {
}
