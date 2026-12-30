package ar.edu.utn.frc.siga.mailbox.internal;

import ar.edu.utn.frc.siga.mailbox.exception.MailboxUnavailableException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("SOL-RN-13: lectura de la casilla por IMAP")
class ImapInboxReaderTest {

    private FakeImapServer server;
    private MailboxProperties properties;
    private ImapInboxReader reader;

    @BeforeEach
    void setUp() throws IOException {
        server = new FakeImapServer("MOVE UIDPLUS");
        server.deliver("INBOX", 77, "graciela@frc.utn.edu.ar", "=?UTF-8?Q?Re:_Qu=C3=ADmica?=", "No me alcanza.");
        properties = new MailboxProperties();
        properties.setAddress("casilla@frc.utn.edu.ar");
        properties.getImap().setHost("127.0.0.1");
        properties.getImap().setPort(server.port());
        properties.getImap().setSsl(false);
        properties.getImap().setUsername("casilla");
        properties.getImap().setPassword("prueba");
        reader = new ImapInboxReader(properties, Clock.fixed(Instant.parse("2026-09-10T12:00:00Z"), ZoneOffset.UTC));
    }

    @AfterEach
    void tearDown() throws IOException {
        server.close();
    }

    @Test
    @DisplayName("lee remitente, asunto, fecha y si está sin leer")
    void readsEnvelopes() {
        List<StoredMail> mails = reader.recent();

        assertThat(mails).hasSize(1);
        StoredMail mail = mails.getFirst();
        assertThat(mail.name()).isEqualTo("Graciela Montoya");
        assertThat(mail.email()).isEqualTo("graciela@frc.utn.edu.ar");
        assertThat(mail.subject()).isEqualTo("Re: Química");
        assertThat(mail.sentAt()).isEqualTo(Instant.parse("2026-09-09T17:32:00Z"));
        assertThat(mail.seen()).isFalse();
        assertThat(mail.outgoing()).isFalse();
        assertThat(mail.key()).isEqualTo(new MailKey("INBOX", 77));
    }

    @Test
    @DisplayName("leer el texto no marca el correo como leído")
    void readsContentWithoutMarkingIt() {
        MailKey key = new MailKey("INBOX", 77);

        assertThat(reader.contents(List.of(key)).get(key).text()).isEqualTo("No me alcanza.");
        assertThat(server.commands).noneMatch(c -> c.contains("STORE")).anyMatch(c -> c.contains("EXAMINE"));
    }

    @Test
    @DisplayName("marca como leído solo cuando se pide")
    void storesTheSeenFlag() {
        reader.markSeen(List.of(new MailKey("INBOX", 77)), true);

        assertThat(server.commands).anyMatch(c -> c.contains("STORE") && c.contains("+FLAGS") && c.contains("\\Seen"));
    }

    @Test
    @DisplayName("sin host no hay recepción; con el servidor caído avisa que no está disponible")
    void reportsConfigurationAndOutage() throws IOException {
        server.close();
        assertThatThrownBy(() -> reader.recent()).isInstanceOf(MailboxUnavailableException.class);

        properties.getImap().setHost("");
        assertThat(reader.isConfigured()).isFalse();
    }

    @Test
    @DisplayName("marcar como leído no borra lo que otro programa dejó marcado para eliminar")
    void markingAsSeenDoesNotExpunge() {
        server.deliver("INBOX", 78, "otro@frc.utn.edu.ar", "Consulta", "Hola").flags.add("\\Deleted");

        reader.markSeen(List.of(new MailKey("INBOX", 77)), true);

        assertThat(server.uids("INBOX")).containsExactly(77L, 78L);
    }
}
