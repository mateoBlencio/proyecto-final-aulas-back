package ar.edu.utn.frc.siga.mailbox.dto;

import java.time.LocalDate;

public record MailFilter(boolean unread, boolean awaitsReply, boolean withAttachments, boolean withRequest,
                         LocalDate from, LocalDate to) {

    public static final MailFilter NONE = new MailFilter(false, false, false, false, null, null);
}
