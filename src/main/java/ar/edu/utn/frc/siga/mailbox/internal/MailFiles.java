package ar.edu.utn.frc.siga.mailbox.internal;

import ar.edu.utn.frc.siga.mailbox.exception.MailAttachmentsTooLargeException;

import java.util.List;

final class MailFiles {

    private static final long MAX_TOTAL_BYTES = 10L * 1024 * 1024;
    private static final int MAX_NAME = 200;

    private MailFiles() {
    }

    static void requireFits(List<MailFile> files) {
        if (files.stream().mapToLong(file -> file.content().length).sum() > MAX_TOTAL_BYTES) {
            throw new MailAttachmentsTooLargeException();
        }
    }

    static String safeName(String name) {
        String safe = name.replaceAll("[\\p{Cntrl}\\\\/:*?\"<>|]+", "_").strip();
        if (safe.isEmpty()) {
            return "adjunto";
        }
        return safe.length() <= MAX_NAME ? safe : safe.substring(safe.length() - MAX_NAME);
    }
}
