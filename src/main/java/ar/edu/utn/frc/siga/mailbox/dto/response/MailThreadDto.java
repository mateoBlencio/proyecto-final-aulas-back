package ar.edu.utn.frc.siga.mailbox.dto.response;

import java.util.List;

public record MailThreadDto(String id, String subject, Long itemId, String name, String email,
                            List<MailMessageDto> messages) {
}
