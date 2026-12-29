package ar.edu.utn.frc.siga.mailbox.internal;

import java.util.List;

record MailContent(String text, List<String> attachments, MailHtml.Rendered html) {

    MailContent(String text, List<String> attachments) {
        this(text, attachments, null);
    }

    int weight() {
        return text.length() + (html == null ? 0 : html.html().length())
                + (html == null || html.quoted() == null ? 0 : html.quoted().length());
    }
}
