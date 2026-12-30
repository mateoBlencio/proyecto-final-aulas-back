package ar.edu.utn.frc.siga.mailbox.internal;

import ar.edu.utn.frc.siga.common.util.Zones;

import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;

final class ForwardedMail {

    private static final DateTimeFormatter DATE =
            DateTimeFormatter.ofPattern("d 'de' MMMM 'de' yyyy, HH:mm", Locale.forLanguageTag("es-AR")).withZone(Zones.LOCAL);

    private ForwardedMail() {
    }

    static List<String> lines(MailThread.Entry original, String text, String ownAddress) {
        String counterpart = original.name() == null || original.name().isBlank() ? original.email()
                : original.name() + " <" + original.email() + ">";
        return Stream.concat(Stream.of("---------- Correo reenviado ----------",
                "De: " + (original.outgoing() ? ownAddress : counterpart),
                "Para: " + (original.outgoing() ? counterpart : ownAddress),
                "Fecha: " + DATE.format(original.at()),
                "Asunto: " + original.subject(),
                ""), text.lines()).toList();
    }
}
