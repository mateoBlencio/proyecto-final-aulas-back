package ar.edu.utn.frc.siga.mailbox.dto.response;

import ar.edu.utn.frc.siga.mailbox.dto.MailReception;

import java.util.List;

public record MailboxDto(String address, MailReception reception, long unreadThreads, long totalThreads,
                         List<MailThreadSummaryDto> threads) {
}
