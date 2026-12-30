package ar.edu.utn.frc.siga.mailbox.internal;

import ar.edu.utn.frc.siga.mailbox.dto.response.MailAttachmentDto;

import java.util.List;

record MailContent(String text, List<MailAttachmentDto> attachments, MailHtml.Rendered html) {

    MailContent(String text, List<MailAttachmentDto> attachments) {
        this(text, attachments, null);
    }

    int weight() {
        return text.length() + (html == null ? 0 : html.html().length())
                + (html == null || html.quoted() == null ? 0 : html.quoted().length());
    }
}
