package ar.edu.utn.frc.siga.mailbox.internal;

import ar.edu.utn.frc.siga.common.util.HtmlText;
import jakarta.mail.MessagingException;
import jakarta.mail.Multipart;
import jakarta.mail.Part;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Pattern;

final class MailText {

    private static final int MAX_PART_BYTES = 1_000_000;
    private static final int MAX_CHARS = 100_000;
    private static final int MAX_DEPTH = 10;
    private static final String TOO_LONG = "El mensaje es demasiado largo para mostrarlo acá. Ábralo en el correo.";
    private static final Pattern QUOTE_INTRO = Pattern.compile("(El|On) .*(escribió|wrote):");
    private static final Pattern ORIGINAL_MARK = Pattern.compile("-{2,} ?(Mensaje original|Original Message) ?-{2,}");

    private MailText() {
    }

    record Split(String body, String quoted) {
    }

    static MailContent contentOf(Part mail) throws MessagingException, IOException {
        List<String> plain = new ArrayList<>();
        List<String> html = new ArrayList<>();
        List<String> attachments = new ArrayList<>();
        collect(mail, plain, html, attachments, 0);
        String text = plain.isEmpty() ? String.join("\n\n", html) : String.join("\n\n", plain);
        return new MailContent(text.replace("\r\n", "\n").strip(), List.copyOf(attachments));
    }

    static Split splitQuoted(String text) {
        String[] lines = text.split("\n", -1);
        for (int i = 0; i < lines.length; i++) {
            if (startsQuote(lines, i)) {
                String body = join(lines, 0, i);
                return body.isEmpty() ? new Split(text, null) : new Split(body, join(lines, i, lines.length));
            }
        }
        return new Split(text, null);
    }

    private static boolean startsQuote(String[] lines, int index) {
        String line = lines[index].strip();
        String withNext = index + 1 < lines.length ? line + " " + lines[index + 1].strip() : line;
        return line.startsWith(">") || QUOTE_INTRO.matcher(line).matches() || QUOTE_INTRO.matcher(withNext).matches()
                || ORIGINAL_MARK.matcher(line).matches();
    }

    private static String join(String[] lines, int from, int to) {
        return String.join("\n", Arrays.asList(lines).subList(from, to)).strip();
    }

    private static void collect(Part part, List<String> plain, List<String> html, List<String> attachments, int depth)
            throws MessagingException, IOException {
        if (depth > MAX_DEPTH) {
            return;
        }
        if (part.isMimeType("multipart/*")) {
            Multipart multipart = (Multipart) part.getContent();
            for (int i = 0; i < multipart.getCount(); i++) {
                collect(multipart.getBodyPart(i), plain, html, attachments, depth + 1);
            }
        } else if (part.getFileName() != null || Part.ATTACHMENT.equalsIgnoreCase(part.getDisposition())) {
            attachments.add(part.getFileName() == null ? "Adjunto sin nombre" : part.getFileName());
        } else if (part.isMimeType("text/plain")) {
            plain.add(read(part));
        } else if (part.isMimeType("text/html")) {
            html.add(HtmlText.of(read(part)));
        }
    }

    private static String read(Part part) throws MessagingException, IOException {
        if (part.getSize() > MAX_PART_BYTES) {
            return TOO_LONG;
        }
        String text = String.valueOf(part.getContent());
        return text.length() > MAX_CHARS ? text.substring(0, MAX_CHARS) : text;
    }
}
