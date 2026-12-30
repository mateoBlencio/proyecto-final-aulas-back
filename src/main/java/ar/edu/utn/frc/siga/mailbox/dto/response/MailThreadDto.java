package ar.edu.utn.frc.siga.mailbox.dto.response;

import ar.edu.utn.frc.siga.mailbox.dto.MailFolder;

import java.util.List;

public record MailThreadDto(String id, MailFolder folder, String spamThreadId, String subject, Long itemId, boolean starred,
                            String name,
                            String email, List<MailMessageDto> messages) {
}
