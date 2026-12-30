package ar.edu.utn.frc.siga.mailbox.internal;

import ar.edu.utn.frc.siga.mailbox.dto.MailFolder;

import java.util.Set;

enum MailArea {
    CONVERSATIONS("", Set.of(MailFolder.INBOX, MailFolder.SENT, MailFolder.ARCHIVE)),
    SPAM("spam-", Set.of(MailFolder.SPAM)),
    TRASH("trash-", Set.of(MailFolder.TRASH));

    private final String idPrefix;
    private final Set<MailFolder> places;

    MailArea(String idPrefix, Set<MailFolder> places) {
        this.idPrefix = idPrefix;
        this.places = places;
    }

    String idPrefix() {
        return idPrefix;
    }

    static MailArea of(MailFolder place) {
        for (MailArea area : values()) {
            if (area.places.contains(place)) {
                return area;
            }
        }
        return CONVERSATIONS;
    }
}
