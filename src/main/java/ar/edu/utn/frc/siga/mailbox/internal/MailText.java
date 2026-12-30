package ar.edu.utn.frc.siga.mailbox.internal;

import ar.edu.utn.frc.siga.mailbox.dto.response.MailAttachmentDto;
import ar.edu.utn.frc.siga.mailbox.exception.MailAttachmentNotReadableException;
import jakarta.mail.internet.MimePart;
import jakarta.mail.internet.MimeUtility;
import ar.edu.utn.frc.siga.common.util.HtmlText;
import jakarta.mail.MessagingException;
import jakarta.mail.Multipart;
import jakarta.mail.Part;

import java.io.IOException;
import java.io.InputStream;
import java.io.UnsupportedEncodingException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;

final class MailText {

    private static final int MAX_PART_BYTES = 1_000_000;
    private static final int MAX_CHARS = 100_000;
    private static final int MAX_INLINE_IMAGES = 10;
    private static final int MAX_ATTACHMENT_BYTES = 25_000_000;
    private static final double BASE64_RATIO = 57.0 / 78;
    private static final int MAX_DEPTH = 10;
    private static final String TOO_LONG = "El mensaje es demasiado largo para mostrarlo acá. Ábralo en el correo.";
    private static final Pattern QUOTE_INTRO = Pattern.compile("(El|On) .*(escribió|wrote):");
    private static final Pattern ORIGINAL_MARK = Pattern.compile("-{2,} ?(Mensaje original|Original Message) ?-{2,}");

    private MailText() {
    }

    record Split(String body, String quoted) {
    }

    static MailContent contentOf(Part mail) throws MessagingException, IOException {
        return read(mail, new Parts());
    }

    static Optional<MailFile> attachment(Part mail, int index) throws MessagingException, IOException {
        Parts parts = new Parts();
        read(mail, parts);
        if (index < 0 || index >= parts.attachments.size()) {
            return Optional.empty();
        }
        Part file = parts.attachments.get(index);
        try (InputStream in = file.getInputStream()) {
            byte[] content = in.readNBytes(MAX_ATTACHMENT_BYTES + 1);
            if (content.length > MAX_ATTACHMENT_BYTES) {
                throw new MailAttachmentNotReadableException();
            }
            return Optional.of(new MailFile(nameOf(file), typeOf(file), content));
        }
    }

    private static List<MailAttachmentDto> described(List<Part> files) throws MessagingException {
        List<MailAttachmentDto> described = new ArrayList<>();
        for (Part file : files) {
            described.add(new MailAttachmentDto(nameOf(file), sizeOf(file)));
        }
        return List.copyOf(described);
    }

    private static String nameOf(Part file) throws MessagingException {
        String name = file.getFileName();
        if (name == null || name.isBlank()) {
            return file.isMimeType("message/rfc822") ? "Correo adjunto.eml" : "Adjunto sin nombre";
        }
        return MailFiles.safeName(decoded(name));
    }

    private static String decoded(String name) {
        try {
            return MimeUtility.decodeText(name);
        } catch (UnsupportedEncodingException e) {
            return name;
        }
    }

    private static String typeOf(Part file) throws MessagingException {
        return file.getContentType().split(";")[0].strip().toLowerCase(Locale.ROOT);
    }

    private static long sizeOf(Part file) throws MessagingException {
        boolean base64 = file instanceof MimePart mime && "base64".equalsIgnoreCase(mime.getEncoding());
        return Math.max(0, base64 ? Math.round(file.getSize() * BASE64_RATIO) : file.getSize());
    }

    private static MailContent read(Part mail, Parts parts) throws MessagingException, IOException {
        collect(mail, parts, false, 0);
        List<String> texts = parts.plain.isEmpty() ? parts.html.stream().map(HtmlText::of).toList() : parts.plain;
        String text = String.join("\n\n", texts).replace("\r\n", "\n").strip();
        String shown = parts.html.isEmpty() ? "" : String.join("", parts.shown);
        Map<String, String> images = new HashMap<>();
        for (Part image : parts.images) {
            String id = contentId(image);
            if (shown.contains("cid:" + id) && fits(image, images)) {
                images.put(id, dataUri(image));
            } else if (image.getFileName() != null) {
                parts.attachments.add(image);
            }
        }
        return new MailContent(text, described(parts.attachments),
                parts.html.isEmpty() ? null : MailHtml.of(shown, images));
    }

    static boolean hasAttachments(Part mail) {
        try {
            return hasAttachments(mail, 0);
        } catch (MessagingException | IOException e) {
            return false;
        }
    }

    private static boolean hasAttachments(Part part, int depth) throws MessagingException, IOException {
        if (depth > MAX_DEPTH) {
            return false;
        }
        if (part.isMimeType("multipart/*")) {
            Multipart multipart = (Multipart) part.getContent();
            for (int i = 0; i < multipart.getCount(); i++) {
                if (hasAttachments(multipart.getBodyPart(i), depth + 1)) {
                    return true;
                }
            }
            return false;
        }
        boolean inlineImage = part.isMimeType("image/*") && contentId(part) != null;
        return !inlineImage && isAttachment(part);
    }

    private static boolean isAttachment(Part part) throws MessagingException {
        return part.getFileName() != null || part.isMimeType("message/rfc822")
                || Part.ATTACHMENT.equalsIgnoreCase(part.getDisposition());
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

    private static final class Parts {
        private final List<String> plain = new ArrayList<>();
        private final List<String> html = new ArrayList<>();
        private final List<String> shown = new ArrayList<>();
        private final List<Part> attachments = new ArrayList<>();
        private final List<Part> images = new ArrayList<>();
    }

    private static void collect(Part part, Parts parts, boolean alternative, int depth)
            throws MessagingException, IOException {
        if (depth > MAX_DEPTH) {
            return;
        }
        if (part.isMimeType("multipart/*")) {
            Multipart multipart = (Multipart) part.getContent();
            for (int i = 0; i < multipart.getCount(); i++) {
                collect(multipart.getBodyPart(i), parts, part.isMimeType("multipart/alternative"), depth + 1);
            }
        } else if (part.isMimeType("image/*") && contentId(part) != null) {
            parts.images.add(part);
        } else if (isAttachment(part)) {
            parts.attachments.add(part);
        } else if (part.isMimeType("text/plain")) {
            String text = read(part, MAX_CHARS);
            parts.plain.add(text);
            if (!alternative) {
                parts.shown.add(MailHtml.ofText(text));
            }
        } else if (part.isMimeType("text/html")) {
            String html = read(part, MAX_PART_BYTES);
            parts.html.add(html);
            parts.shown.add(html);
        }
    }

    private static String contentId(Part part) throws MessagingException {
        String[] header = part.getHeader("Content-ID");
        return header == null ? null : header[0].strip().replaceAll("^<|>$", "");
    }

    private static boolean fits(Part image, Map<String, String> images) {
        try {
            return image.getSize() <= MAX_PART_BYTES && images.size() < MAX_INLINE_IMAGES;
        } catch (MessagingException e) {
            return false;
        }
    }

    private static String dataUri(Part image) throws MessagingException, IOException {
        String type = image.getContentType().split(";")[0].strip().toLowerCase(Locale.ROOT);
        try (InputStream content = image.getInputStream()) {
            return "data:" + type + ";base64,"
                    + Base64.getEncoder().encodeToString(content.readNBytes(MAX_PART_BYTES));
        }
    }

    private static String read(Part part, int maxChars) throws MessagingException, IOException {
        if (part.getSize() > MAX_PART_BYTES) {
            return TOO_LONG;
        }
        String text = String.valueOf(part.getContent());
        return text.length() > maxChars ? text.substring(0, maxChars) : text;
    }
}
