package ar.edu.utn.frc.siga.mailbox.internal;

import java.util.regex.Pattern;

public record MailFile(String name, String contentType, byte[] content) {

    private static final Pattern TYPE = Pattern.compile("[\\w.+-]+/[\\w.+-]+");

    public static MailFile uploaded(String name, String contentType, byte[] content) {
        boolean known = contentType != null && TYPE.matcher(contentType).matches() && contentType.length() <= 150;
        return new MailFile(MailFiles.safeName(name == null ? "" : name),
                known ? contentType : "application/octet-stream", content);
    }
}
