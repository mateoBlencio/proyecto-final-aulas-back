package ar.edu.utn.frc.siga.mailbox.internal;

import ar.edu.utn.frc.siga.common.util.Hashes;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

record MailThreadKey(MailArea area, String subject, String email) {

    private static final Pattern REPLY_PREFIX =
            Pattern.compile("^(re|rv|res|fw|fwd)\\s*:\\s*", Pattern.CASE_INSENSITIVE);
    private static final Pattern ITEM = Pattern.compile("pedido #(\\d{1,18})", Pattern.CASE_INSENSITIVE);

    static MailThreadKey of(MailArea area, String subject, String email) {
        return new MailThreadKey(area, baseSubject(subject).toLowerCase(Locale.ROOT), email.toLowerCase(Locale.ROOT));
    }

    static String baseSubject(String subject) {
        String base = subject.replaceAll("\\s+", " ").strip();
        Matcher prefix = REPLY_PREFIX.matcher(base);
        while (prefix.find()) {
            base = base.substring(prefix.end());
            prefix = REPLY_PREFIX.matcher(base);
        }
        return base;
    }

    String id() {
        return area.idPrefix() + Hashes.sha256Hex(subject, email).substring(0, 32);
    }

    MailThreadKey in(MailArea other) {
        return new MailThreadKey(other, subject, email);
    }

    Long itemId() {
        Matcher item = ITEM.matcher(subject);
        return item.find() ? Long.valueOf(item.group(1)) : null;
    }
}
