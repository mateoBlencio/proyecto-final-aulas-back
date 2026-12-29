package ar.edu.utn.frc.siga.mailbox.internal;

import ar.edu.utn.frc.siga.mailbox.exception.MailboxUnavailableException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("SOL-RN-11: lectura de la casilla por IMAP")
class ImapInboxReaderTest {

    private ScriptedImapServer server;
    private MailboxProperties properties;
    private ImapInboxReader reader;

    @BeforeEach
    void setUp() throws IOException {
        server = new ScriptedImapServer();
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

    private static final class ScriptedImapServer implements AutoCloseable {
        private final ServerSocket socket = new ServerSocket(0, 10, InetAddress.getByName("127.0.0.1"));
        private final List<String> commands = new CopyOnWriteArrayList<>();

        ScriptedImapServer() throws IOException {
            Thread.ofVirtual().start(() -> {
                while (!socket.isClosed()) {
                    try {
                        Socket client = socket.accept();
                        Thread.ofVirtual().start(() -> serve(client));
                    } catch (IOException e) {
                        return;
                    }
                }
            });
        }

        int port() {
            return socket.getLocalPort();
        }

        private void serve(Socket client) {
            try (client; BufferedReader in = new BufferedReader(
                    new InputStreamReader(client.getInputStream(), StandardCharsets.UTF_8))) {
                OutputStream out = client.getOutputStream();
                write(out, "* OK listo");
                String line;
                while ((line = in.readLine()) != null) {
                    commands.add(line);
                    String tag = line.substring(0, line.indexOf(' '));
                    answer(out, line.substring(tag.length() + 1).toUpperCase());
                    write(out, tag + " OK [READ-WRITE] hecho");
                }
            } catch (IOException e) {
                return;
            }
        }

        private static void answer(OutputStream out, String command) throws IOException {
            if (command.startsWith("CAPABILITY")) {
                write(out, "* CAPABILITY IMAP4rev1");
            } else if (command.startsWith("LIST")) {
                write(out, "* LIST (\\HasNoChildren) \"/\" \"INBOX\"");
            } else if (command.startsWith("SELECT") || command.startsWith("EXAMINE")) {
                write(out, "* 1 EXISTS");
                write(out, "* 0 RECENT");
                write(out, "* FLAGS (\\Seen)");
                write(out, "* OK [PERMANENTFLAGS (\\Seen)] ok");
                write(out, "* OK [UIDVALIDITY 1] ok");
                write(out, "* OK [UIDNEXT 78] ok");
            } else if (command.contains("BODY.PEEK[TEXT]") || command.contains("BODY.PEEK[1]")) {
                String section = command.contains("[TEXT]") ? "TEXT" : "1";
                write(out, "* 1 FETCH (UID 77 BODY[" + section + "] {14}\r\nNo me alcanza.)");
            } else if (command.contains("ENVELOPE")) {
                write(out, "* 1 FETCH (UID 77 FLAGS () INTERNALDATE \"09-Sep-2026 14:32:00 -0300\" RFC822.SIZE 400 "
                        + "ENVELOPE (\"Wed, 9 Sep 2026 14:32:00 -0300\" \"=?UTF-8?Q?Re:_Qu=C3=ADmica?=\" "
                        + "((\"Graciela Montoya\" NIL \"graciela\" \"frc.utn.edu.ar\")) NIL NIL "
                        + "((NIL NIL \"casilla\" \"frc.utn.edu.ar\")) NIL NIL NIL \"<m77@x>\") "
                        + "BODYSTRUCTURE (\"TEXT\" \"PLAIN\" (\"CHARSET\" \"UTF-8\") NIL NIL \"8BIT\" 14 1 NIL NIL NIL NIL))");
            } else if (command.contains("BODYSTRUCTURE")) {
                write(out, "* 1 FETCH (UID 77 BODYSTRUCTURE (\"TEXT\" \"PLAIN\" (\"CHARSET\" \"UTF-8\") NIL NIL \"8BIT\" 14 1 "
                        + "NIL NIL NIL NIL))");
            } else if (command.startsWith("UID FETCH")) {
                write(out, "* 1 FETCH (UID 77)");
            }
        }

        private static void write(OutputStream out, String line) throws IOException {
            out.write((line + "\r\n").getBytes(StandardCharsets.UTF_8));
            out.flush();
        }

        @Override
        public void close() throws IOException {
            socket.close();
        }
    }
}
