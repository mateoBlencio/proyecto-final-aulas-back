package ar.edu.utn.frc.siga.mailbox.internal;

import java.util.List;

record MailContent(String text, List<String> attachments) {
}
